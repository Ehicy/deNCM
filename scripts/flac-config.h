/* libFLAC 1.5.0 minimal config (replaces configure) - shared by Android and host builds. */
#ifndef DENCM_FLAC_CONFIG_H
#define DENCM_FLAC_CONFIG_H

#define PACKAGE_VERSION "1.5.0"
#define PACKAGE_NAME "flac"
#define FLAC__HAS_OGG 0
#define FLAC__NO_ASM
#define FLAC__NO_DLL
#define HAVE_LROUND 1
#define HAVE_FSEEKO 1
#define NDEBUG 1

#endif /* DENCM_FLAC_CONFIG_H */
