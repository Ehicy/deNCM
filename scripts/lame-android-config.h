/* LAME 3.100 minimal config for Android builds (NDK clang, LP64 ABI).
 * Replaces the configure-generated config.h; forced into every lame TU via -include.
 * ASCII-only on purpose (encoding-safe). */
#ifndef DENCM_LAME_CONFIG_H
#define DENCM_LAME_CONFIG_H

typedef float ieee754_float32_t;
typedef double ieee754_float64_t;
typedef long double ieee854_float80_t;

#define HAVE_STRCHR 1
#define HAVE_MEMCPY 1
#define HAVE_ERRNO_H 1
#define HAVE_FCNTL_H 1
#define HAVE_LIMITS_H 1
#define HAVE_STRING_H 1
#define HAVE_STDINT_H 1
#define HAVE_INTTYPES_H 1
#define STDC_HEADERS 1

#define PACKAGE "libmp3lame"
#define VERSION "3.100"

#endif /* DENCM_LAME_CONFIG_H */
