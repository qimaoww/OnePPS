// SPDX-License-Identifier: GPL-2.0-only
/*
 * oplus_batt_unlock.c - Zero-offset, zero-flash, hot-switch OPLUS battery
 * capacity unlock (GAUGE_TERM_VOLTAGE / GAUGE_SHUTDOWN_VOLTAGE / FV_MAX / FV_MIN)
 * kernel module for Android 14 GKI 6.1.x (ColorOS 15 / 16 / 17).
 *
 * Architecture:
 *  - Imports ONLY 6 frozen Android 14 GKI 6.1 core kernel symbols (identical CRCs
 *    across 6.1.75 / 6.1.118 / 6.1.128 / 6.1.134 / 6.1.141 / 6.1.157 / 6.1.172).
 *  - ZERO hardcoded struct offsets into oplus_chg_v2.ko: resolves official OPLUS
 *    votable APIs (find_votable / vote_override / get_effective_result) via
 *    register_kprobe("kallsyms_lookup_name") with strict kCFI pre-word checks.
 *  - Exposes 4 writable hot-switch sysfs parameters (term_mv, shutdown_mv,
 *    fv_max_mv, fv_min_mv). Writing 0 revokes the override immediately without
 *    rebooting, restoring ColorOS factory strategy; writing a valid mV value
 *    invokes vote_override() which triggers official callbacks (including TI
 *    BQ28Z610 DataFlash 0x004A/0x45BE/0x45C3 readback-verified write and
 *    vbat_uv / wired FV updates) while blocking DDRC ramp-up votes.
 *  - Pins module via __module_get() before invoking vote_override() because
 *    oplus votable stores client_str pointer in v->override_client without copy.
 */

typedef unsigned char u8;
typedef unsigned short u16;
typedef unsigned int u32;
typedef signed int s32;
typedef unsigned long size_t;
typedef unsigned long long u64;

#define NULL   ((void *)0)
#define EBUSY  16
#define ENODEV 19
#define EINVAL 22
#define EOPNOTSUPP 95

#define KERN_INFO "\001" "6"
#define KERN_ERR  "\001" "3"

#define UNLOCK_VOTER_NAME "ONEPPS_UNLOCK_VOTER"

/* Safety voltage bounds (mV) */
#define TERM_MIN_MV     2500
#define TERM_MAX_MV     3500
#define SHUT_MIN_MV     2500
#define SHUT_MAX_MV     3500
#define FV_MIN_BOUND_MV 4100
#define FV_MAX_BOUND_MV 4550

struct kernel_param;

/* 6 frozen Android 14 GKI 6.1 core kernel imports (zero oplus_chg_v2 CRC dependency) */
extern int _printk(const char *, ...);
extern int register_kprobe(void *);
extern void unregister_kprobe(void *);
extern void __module_get(void *);
extern char __this_module;

/* Writable hot-switch parameters (0 = factory strategy / revoke override) */
int term_mv = 0;
int shutdown_mv = 0;
int fv_max_mv = 0;
int fv_min_mv = 0;

/* Read-only identity & diagnostic parameters */
int ko_rev = 1;
int status = 0;
int failure_code = 0;
int cfi_hashes_match = 0;
int param_cfi_match = 0;
int module_pinned = 0;
int has_term = 0;
int has_shutdown = 0;
int has_fv_max = 0;
int has_fv_min = 0;
int active_term_mv = 0;
int active_shutdown_mv = 0;
int active_fv_max_mv = 0;
int active_fv_min_mv = 0;
int eff_term_mv = 0;
int eff_shutdown_mv = 0;
int eff_fv_max_mv = 0;
int eff_fv_min_mv = 0;

/* Persistent runtime handles */
static int g_active = 0;
static int g_busy = 0;
static void *g_fn_find_votable;
static void *g_fn_vote_override;
static void *g_fn_get_effective_result;
static void *g_v_term;
static void *g_v_shut;
static void *g_v_fv_max;
static void *g_v_fv_min;

/* hlist (16), list (16), nmissed (8), addr (8), symbol_name (8), tail */
static unsigned char kprobe_storage[256] __attribute__((aligned(16)));

__attribute__((no_sanitize("kcfi"), noinline))
static unsigned long guarded_lookup(void *address, const char *name)
{
	typedef unsigned long (*lookup_fn)(const char *);
	return ((lookup_fn)address)(name);
}

__attribute__((no_sanitize("kcfi"), noinline))
static void *guarded_find_votable(void *address, const char *name)
{
	typedef void *(*find_v_fn)(const char *);
	return ((find_v_fn)address)(name);
}

__attribute__((no_sanitize("kcfi"), noinline))
static int guarded_vote_override(void *address, void *votable, const char *client,
				 int enabled, int val, int step)
{
	typedef int (*override_fn)(void *, const char *, _Bool, int, _Bool);
	return ((override_fn)address)(votable, client, (_Bool)(enabled != 0), val, (_Bool)(step != 0));
}

__attribute__((no_sanitize("kcfi"), noinline))
static int guarded_get_effective(void *address, void *votable)
{
	typedef int (*eff_fn)(void *);
	return ((eff_fn)address)(votable);
}

static void *lookup_sym(void *lookup_addr, const char *name)
{
	return (void *)guarded_lookup(lookup_addr, name);
}

static int cfi_is(void *address, u32 expected)
{
	return address && *(volatile u32 *)((u8 *)address - 4) == expected;
}

static int parse_nonneg_int(const char *val, int *out)
{
	u32 acc = 0;
	int digits = 0;

	if (!val || !out)
		return -EINVAL;
	while (*val == ' ' || *val == '\t')
		++val;
	while (*val >= '0' && *val <= '9') {
		if (digits >= 6)
			return -EINVAL;
		acc = acc * 10U + (u32)(*val - '0');
		++digits;
		++val;
	}
	if (digits == 0)
		return -EINVAL;
	while (*val == ' ' || *val == '\t' || *val == '\n' || *val == '\r')
		++val;
	if (*val != '\0')
		return -EINVAL;
	*out = (int)acc;
	return 0;
}

static int format_int_line(char *buf, int v)
{
	char tmp[16];
	int n = 0;
	int pos = 0;
	u32 uv;

	if (v < 0) {
		buf[pos++] = '-';
		uv = (u32)(-(long)v);
	} else {
		uv = (u32)v;
	}
	if (uv == 0) {
		buf[pos++] = '0';
	} else {
		while (uv > 0 && n < 15) {
			tmp[n++] = (char)('0' + (uv % 10U));
			uv /= 10U;
		}
		while (n > 0)
			buf[pos++] = tmp[--n];
	}
	buf[pos++] = '\n';
	buf[pos] = '\0';
	return pos;
}

static int valid_mv_or_zero(int mv, int min_mv, int max_mv)
{
	return mv == 0 || (mv >= min_mv && mv <= max_mv);
}

static void refresh_effective_cache(void)
{
	if (g_v_term && g_fn_get_effective_result)
		eff_term_mv = guarded_get_effective(g_fn_get_effective_result, g_v_term);
	if (g_v_shut && g_fn_get_effective_result)
		eff_shutdown_mv = guarded_get_effective(g_fn_get_effective_result, g_v_shut);
	if (g_v_fv_max && g_fn_get_effective_result)
		eff_fv_max_mv = guarded_get_effective(g_fn_get_effective_result, g_v_fv_max);
	if (g_v_fv_min && g_fn_get_effective_result)
		eff_fv_min_mv = guarded_get_effective(g_fn_get_effective_result, g_v_fv_min);
}

static int apply_one_votable(void *votable, const char *vname, int target_mv,
			     int *active_slot, int *param_slot)
{
	int rc;
	int eff;

	if (!votable) {
		if (target_mv == 0) {
			*active_slot = 0;
			*param_slot = 0;
			return 0;
		}
		_printk(KERN_ERR "OPLUS_BATT_UNLOCK: votable %s unavailable\n", vname);
		return -ENODEV;
	}

	/* Idempotent skip to avoid unnecessary BQ28Z610 I2C/flash writes */
	if (target_mv == *active_slot) {
		if (target_mv == 0) {
			*param_slot = 0;
			return 0;
		}
		eff = guarded_get_effective(g_fn_get_effective_result, votable);
		if (eff == target_mv) {
			*param_slot = target_mv;
			return 0;
		}
	}

	rc = guarded_vote_override(g_fn_vote_override, votable, UNLOCK_VOTER_NAME,
				   target_mv > 0 ? 1 : 0, target_mv, 0);
	if (rc != 0) {
		_printk(KERN_ERR "OPLUS_BATT_UNLOCK: vote_override(%s, %d) failed rc=%d\n",
			vname, target_mv, rc);
		return rc;
	}

	*active_slot = target_mv;
	*param_slot = target_mv;
	refresh_effective_cache();
	_printk(KERN_INFO "OPLUS_BATT_UNLOCK: %s -> %d mV (eff term=%d shut=%d fv_max=%d fv_min=%d)\n",
		vname, target_mv, eff_term_mv, eff_shutdown_mv, eff_fv_max_mv, eff_fv_min_mv);
	return 0;
}

static int handle_param_set(const char *val, int min_mv, int max_mv,
			    void *votable, const char *vname,
			    int *active_slot, int *param_slot)
{
	int parsed = 0;
	int rc;

	if (parse_nonneg_int(val, &parsed) != 0)
		return -EINVAL;
	if (!valid_mv_or_zero(parsed, min_mv, max_mv))
		return -EINVAL;

	if (!g_active) {
		*param_slot = parsed;
		return 0;
	}

	if (__atomic_exchange_n(&g_busy, 1, __ATOMIC_ACQ_REL) != 0)
		return -EBUSY;

	rc = apply_one_votable(votable, vname, parsed, active_slot, param_slot);
	__atomic_store_n(&g_busy, 0, __ATOMIC_RELEASE);
	return rc;
}

int bu_term_set(const char *val, const struct kernel_param *kp)
{
	(void)kp;
	return handle_param_set(val, TERM_MIN_MV, TERM_MAX_MV,
				g_v_term, "GAUGE_TERM_VOLTAGE",
				&active_term_mv, &term_mv);
}

int bu_term_get(char *buffer, const struct kernel_param *kp)
{
	(void)kp;
	return format_int_line(buffer, g_active ? active_term_mv : term_mv);
}

int bu_shutdown_set(const char *val, const struct kernel_param *kp)
{
	(void)kp;
	return handle_param_set(val, SHUT_MIN_MV, SHUT_MAX_MV,
				g_v_shut, "GAUGE_SHUTDOWN_VOLTAGE",
				&active_shutdown_mv, &shutdown_mv);
}

int bu_shutdown_get(char *buffer, const struct kernel_param *kp)
{
	(void)kp;
	return format_int_line(buffer, g_active ? active_shutdown_mv : shutdown_mv);
}

int bu_fv_max_set(const char *val, const struct kernel_param *kp)
{
	(void)kp;
	return handle_param_set(val, FV_MIN_BOUND_MV, FV_MAX_BOUND_MV,
				g_v_fv_max, "FV_MAX",
				&active_fv_max_mv, &fv_max_mv);
}

int bu_fv_max_get(char *buffer, const struct kernel_param *kp)
{
	(void)kp;
	return format_int_line(buffer, g_active ? active_fv_max_mv : fv_max_mv);
}

int bu_fv_min_set(const char *val, const struct kernel_param *kp)
{
	(void)kp;
	return handle_param_set(val, FV_MIN_BOUND_MV, FV_MAX_BOUND_MV,
				g_v_fv_min, "FV_MIN",
				&active_fv_min_mv, &fv_min_mv);
}

int bu_fv_min_get(char *buffer, const struct kernel_param *kp)
{
	(void)kp;
	return format_int_line(buffer, g_active ? active_fv_min_mv : fv_min_mv);
}

static int resolve_symbols(void)
{
	void *lookup_addr;
	void *fn_find;
	void *fn_override;
	void *fn_eff;
	void *fn_pset;
	void *fn_pget;

	*(const char **)(kprobe_storage + 48) = "kallsyms_lookup_name";
	if (register_kprobe(kprobe_storage) != 0) {
		_printk(KERN_ERR "OPLUS_BATT_UNLOCK: register_kprobe failed\n");
		return 0;
	}
	lookup_addr = *(void **)(kprobe_storage + 40);
	unregister_kprobe(kprobe_storage);

	if (!cfi_is(lookup_addr, 0xaa7e236fU)) {
		_printk(KERN_ERR "OPLUS_BATT_UNLOCK: kallsyms_lookup_name kCFI mismatch\n");
		return 0;
	}

	fn_find     = lookup_sym(lookup_addr, "find_votable");
	fn_override = lookup_sym(lookup_addr, "vote_override");
	fn_eff      = lookup_sym(lookup_addr, "get_effective_result");
	fn_pset     = lookup_sym(lookup_addr, "param_set_int");
	fn_pget     = lookup_sym(lookup_addr, "param_get_int");

	if (!cfi_is(fn_find, 0x5f24bcacU) ||
	    !cfi_is(fn_override, 0xef4879dbU) ||
	    !cfi_is(fn_eff, 0x7b28f321U) ||
	    !fn_pset || !fn_pget) {
		_printk(KERN_ERR "OPLUS_BATT_UNLOCK: votable symbol or kCFI verification failed\n");
		return 0;
	}
	cfi_hashes_match = 1;

	/* Verify our custom kernel_param_ops set/get kCFI hashes match kernel param_set_int/param_get_int */
	if (*(volatile u32 *)((u8 *)bu_term_set - 4) != *(volatile u32 *)((u8 *)fn_pset - 4) ||
	    *(volatile u32 *)((u8 *)bu_term_get - 4) != *(volatile u32 *)((u8 *)fn_pget - 4)) {
		_printk(KERN_ERR "OPLUS_BATT_UNLOCK: param_ops kCFI mismatch\n");
		return 0;
	}
	param_cfi_match = 1;

	g_fn_find_votable = fn_find;
	g_fn_vote_override = fn_override;
	g_fn_get_effective_result = fn_eff;
	return 1;
}

__attribute__((section(".init.text")))
int init_module(void)
{
	int rc;

	status = 0;
	if (!valid_mv_or_zero(term_mv, TERM_MIN_MV, TERM_MAX_MV) ||
	    !valid_mv_or_zero(shutdown_mv, SHUT_MIN_MV, SHUT_MAX_MV) ||
	    !valid_mv_or_zero(fv_max_mv, FV_MIN_BOUND_MV, FV_MAX_BOUND_MV) ||
	    !valid_mv_or_zero(fv_min_mv, FV_MIN_BOUND_MV, FV_MAX_BOUND_MV)) {
		_printk(KERN_ERR "OPLUS_BATT_UNLOCK: invalid initial params (term=%d shut=%d fv_max=%d fv_min=%d)\n",
			term_mv, shutdown_mv, fv_max_mv, fv_min_mv);
		failure_code = 1;
		status = -1;
		return -EINVAL;
	}

	if (!resolve_symbols()) {
		failure_code = 2;
		status = -2;
		return -EOPNOTSUPP;
	}

	g_v_term   = guarded_find_votable(g_fn_find_votable, "GAUGE_TERM_VOLTAGE");
	g_v_shut   = guarded_find_votable(g_fn_find_votable, "GAUGE_SHUTDOWN_VOLTAGE");
	g_v_fv_max = guarded_find_votable(g_fn_find_votable, "FV_MAX");
	g_v_fv_min = guarded_find_votable(g_fn_find_votable, "FV_MIN");

	has_term     = g_v_term ? 1 : 0;
	has_shutdown = g_v_shut ? 1 : 0;
	has_fv_max   = g_v_fv_max ? 1 : 0;
	has_fv_min   = g_v_fv_min ? 1 : 0;

	if (!has_term && !has_shutdown && !has_fv_max && !has_fv_min) {
		_printk(KERN_ERR "OPLUS_BATT_UNLOCK: no supported OPLUS voltage votables found\n");
		failure_code = 3;
		status = -3;
		return -ENODEV;
	}

	/* Pin before first vote_override so UNLOCK_VOTER_NAME pointer can never dangle */
	__module_get(&__this_module);
	module_pinned = 1;
	refresh_effective_cache();

	if (term_mv > 0) {
		rc = apply_one_votable(g_v_term, "GAUGE_TERM_VOLTAGE", term_mv, &active_term_mv, &term_mv);
		if (rc != 0)
			failure_code = 10;
	}
	if (shutdown_mv > 0) {
		rc = apply_one_votable(g_v_shut, "GAUGE_SHUTDOWN_VOLTAGE", shutdown_mv, &active_shutdown_mv, &shutdown_mv);
		if (rc != 0 && !failure_code)
			failure_code = 11;
	}
	if (fv_max_mv > 0) {
		rc = apply_one_votable(g_v_fv_max, "FV_MAX", fv_max_mv, &active_fv_max_mv, &fv_max_mv);
		if (rc != 0 && !failure_code)
			failure_code = 12;
	}
	if (fv_min_mv > 0) {
		rc = apply_one_votable(g_v_fv_min, "FV_MIN", fv_min_mv, &active_fv_min_mv, &fv_min_mv);
		if (rc != 0 && !failure_code)
			failure_code = 13;
	}

	g_active = 1;
	status = 2;
	_printk(KERN_INFO "OPLUS_BATT_UNLOCK: READY rev=%d avail=%d/%d/%d/%d active=%d/%d/%d/%d eff=%d/%d/%d/%d\n",
		ko_rev, has_term, has_shutdown, has_fv_max, has_fv_min,
		active_term_mv, active_shutdown_mv, active_fv_max_mv, active_fv_min_mv,
		eff_term_mv, eff_shutdown_mv, eff_fv_max_mv, eff_fv_min_mv);
	return 0;
}

__attribute__((section(".exit.text")))
void cleanup_module(void)
{
	_printk(KERN_INFO "OPLUS_BATT_UNLOCK: unloaded\n");
}
