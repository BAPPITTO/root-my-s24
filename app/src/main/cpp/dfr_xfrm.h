/*
 * Manage xfrm SAs directly through netlink (rather than Android's IpSecManager).
 *
 * Why not IpSecManager: DirtyFrag needs to specify three SA fields itself:
 *   * SPI (the packet SPI must match the SA, or the kernel cannot find it with xfrm_state_lookup);
 *   * alg_trunc_len (determines the number of ICV bytes in each packet, i.e. authsize);
 *   * UDP encapsulation ports (encap_sport/dport).
 * IpSecManager manages all of these and exposes no way to read them back (IpSecTransform
 * does not even have getSpi()). In testing, SAs created with it caused
 * XfrmInNoStates / XfrmInStateProtoError, so this uses the public kernel xfrm interface
 * directly (<linux/xfrm.h>).
 */
#ifndef DFR_XFRM_H
#define DFR_XFRM_H

#include <stddef.h>
#include <stdint.h>

/** Create an SA. Returns 0 on success or -errno on failure. */
int dfr_sa_add(uint32_t spi,
               const uint8_t *crypt_key, size_t crypt_key_len,
               const uint8_t *auth_key, size_t auth_key_len,
               int auth_trunc_bits,
               uint16_t encap_port);

/** Delete an SA (deleting it more than once is not an error). Returns 0 or -errno. */
int dfr_sa_del(uint32_t spi);

/**
 * Open a UDP socket bound to 127.0.0.1:port and declare UDP_ENCAP=ESPINUDP.
 * ESP-in-UDP packets received on this port will use the kernel's esp4 inbound path.
 * @return file descriptor, or -errno on failure.
 */
int dfr_open_encap_socket(uint16_t port);

#endif /* DFR_XFRM_H */
