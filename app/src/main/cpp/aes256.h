/*
 * Single-block AES-256-ECB decryption (FIPS 197).
 *
 * This has one purpose: DirtyFrag constructs an IV so that the plaintext decrypted by the
 * kernel is exactly the content we want to write to the file. ESP CBC decryption is
 *     plaintext = AES_DEC(key, C_old) XOR IV
 * where C_old is the current 16-byte content of the target page, so
 *     IV = AES_DEC(key, C_old) XOR C_new
 * Therefore, only single-block decryption is needed; neither encryption nor CBC chaining is required.
 */
#ifndef DFR_AES256_H
#define DFR_AES256_H

#include <stdint.h>

void aes256_ecb_decrypt(const uint8_t key[32], const uint8_t in[16], uint8_t out[16]);

#endif /* DFR_AES256_H */
