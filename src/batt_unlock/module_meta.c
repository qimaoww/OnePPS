// SPDX-License-Identifier: GPL-2.0-only
#include "batt_unlock_profile.h"

typedef unsigned char u8;
typedef unsigned short u16;
typedef unsigned int u32;
typedef unsigned long long u64;

struct kernel_param;

extern int init_module(void);
extern void cleanup_module(void);
extern const char param_ops_int[];

extern int bu_term_set(const char *val, const struct kernel_param *kp);
extern int bu_term_get(char *buffer, const struct kernel_param *kp);
extern int bu_shutdown_set(const char *val, const struct kernel_param *kp);
extern int bu_shutdown_get(char *buffer, const struct kernel_param *kp);
extern int bu_fv_max_set(const char *val, const struct kernel_param *kp);
extern int bu_fv_max_get(char *buffer, const struct kernel_param *kp);
extern int bu_fv_min_set(const char *val, const struct kernel_param *kp);
extern int bu_fv_min_get(char *buffer, const struct kernel_param *kp);

struct raw_module {
	u8 pad0[0x18];
	char name[56];
	u8 pad1[0x170 - 0x50];
	int (*init)(void);
	u8 pad2[0x3d8 - 0x178];
	void (*exit)(void);
	u8 pad3[0x440 - 0x3e0];
};
_Static_assert(sizeof(struct raw_module) == 0x440, "module size");

__attribute__((section(".gnu.linkonce.this_module"), used, aligned(64)))
struct raw_module __this_module = {
	.name = "oplus_batt_unlock",
	.init = init_module,
	.exit = cleanup_module,
};

struct kernel_param_ops {
	u32 flags;
	int (*set)(const char *val, const struct kernel_param *kp);
	int (*get)(char *buffer, const struct kernel_param *kp);
	void (*free)(void *arg);
};
_Static_assert(sizeof(struct kernel_param_ops) == 32, "kernel_param_ops size");

static const struct kernel_param_ops term_param_ops = {
	.flags = 0, .set = bu_term_set, .get = bu_term_get, .free = (void *)0,
};
static const struct kernel_param_ops shutdown_param_ops = {
	.flags = 0, .set = bu_shutdown_set, .get = bu_shutdown_get, .free = (void *)0,
};
static const struct kernel_param_ops fv_max_param_ops = {
	.flags = 0, .set = bu_fv_max_set, .get = bu_fv_max_get, .free = (void *)0,
};
static const struct kernel_param_ops fv_min_param_ops = {
	.flags = 0, .set = bu_fv_min_set, .get = bu_fv_min_get, .free = (void *)0,
};

struct raw_kernel_param {
	const char *name;
	void *mod;
	const void *ops;
	u16 perm;
	signed char level;
	u8 flags;
	u32 pad;
	void *arg;
};
_Static_assert(sizeof(struct raw_kernel_param) == 40, "parameter size");

#define PARAM_RO(var) \
	extern int var; \
	__attribute__((section("__param"), used, aligned(8))) \
	static const struct raw_kernel_param param_##var = { \
		.name = #var, .mod = &__this_module, .ops = param_ops_int, \
		.perm = 0444, .level = -1, .arg = &var \
	}

#define PARAM_RW(var, custom_ops) \
	extern int var; \
	__attribute__((section("__param"), used, aligned(8))) \
	static const struct raw_kernel_param param_##var = { \
		.name = #var, .mod = &__this_module, .ops = &(custom_ops), \
		.perm = 0644, .level = -1, .arg = &var \
	}

/* Writable hot-switch control parameters */
PARAM_RW(term_mv, term_param_ops);
PARAM_RW(shutdown_mv, shutdown_param_ops);
PARAM_RW(fv_max_mv, fv_max_param_ops);
PARAM_RW(fv_min_mv, fv_min_param_ops);

/* Read-only diagnostic & state parameters */
PARAM_RO(ko_rev);
PARAM_RO(status);
PARAM_RO(failure_code);
PARAM_RO(cfi_hashes_match);
PARAM_RO(param_cfi_match);
PARAM_RO(module_pinned);
PARAM_RO(has_term);
PARAM_RO(has_shutdown);
PARAM_RO(has_fv_max);
PARAM_RO(has_fv_min);
PARAM_RO(active_term_mv);
PARAM_RO(active_shutdown_mv);
PARAM_RO(active_fv_max_mv);
PARAM_RO(active_fv_min_mv);
PARAM_RO(eff_term_mv);
PARAM_RO(eff_shutdown_mv);
PARAM_RO(eff_fv_max_mv);
PARAM_RO(eff_fv_min_mv);

struct version_info { u64 crc; char name[56]; };
__attribute__((section("__versions"), used, aligned(8)))
static const struct version_info versions[] = { BATT_UNLOCK_VERSIONS };

#define INFO(name, text) \
	__attribute__((section(".modinfo"), used, aligned(1))) \
	static const char info_##name[] = text

INFO(vermagic, "vermagic=" BATT_UNLOCK_VERMAGIC);
INFO(name, "name=oplus_batt_unlock");
INFO(version, "version=1");
INFO(license, "license=GPL");
INFO(description, "description=OnePPS zero-offset GKI 6.1 OPLUS battery capacity unlock (GAUGE_TERM/SHUTDOWN/FV_MAX/FV_MIN)");
INFO(depends, "depends=");
INFO(parm1, "parm=term_mv:0=stock, 2500-3500=GAUGE_TERM_VOLTAGE override mV");
INFO(parm2, "parm=shutdown_mv:0=stock, 2500-3500=GAUGE_SHUTDOWN_VOLTAGE override mV");
INFO(parm3, "parm=fv_max_mv:0=stock, 4100-4550=FV_MAX override mV");
INFO(parm4, "parm=fv_min_mv:0=stock, 4100-4550=FV_MIN override mV");

__asm__(".pushsection .plt,\"ax\",@progbits\n.balign 16\n.byte 0\n.popsection\n"
	".pushsection .init.plt,\"ax\",@progbits\n.balign 16\n.byte 0\n.popsection\n"
	".pushsection .text.ftrace_trampoline,\"ax\",@progbits\n.balign 16\n.byte 0\n.popsection\n");
