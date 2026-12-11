/*
 * SHA-256 and HMAC-SHA256 used by the DirtyFrag engine.
 *
 * Why implement this instead of linking OpenSSL: the NDK does not include libcrypto by
 * default, and the version of /system/lib64/libcrypto.so varies by device and its symbols
 * are not guaranteed to be stable. We need only HMAC-SHA256 for a fixed purpose (ESP ICV),
 * so a standard implementation (FIPS 180-4 / RFC 2104) is more controlled and smaller.
 */
#ifndef DFR_SHA256_H
#define DFR_SHA256_H

#include <stddef.h>
#include <stdint.h>

/** HMAC-SHA256: output is always 32 bytes. */
void dfr_hmac_sha256(const uint8_t *key, size_t key_len,
                     const uint8_t *msg, size_t msg_len,
                     uint8_t out[32]);

#endif /* DFR_SHA256_H */
