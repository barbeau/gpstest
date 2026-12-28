# OSNMA test data

These files come from the OSNMA test vectors published by the European GNSS Service Centre
(GSC), https://www.gsc-europa.eu/support-to-developers/osnma-test-vectors, which are intended for
receiver developers to validate their OSNMA implementations:

- `16_AUG_2023_GST_05_00_01_8min.csv`: scenario "configuration 1" (16 August 2023, 05:00:01
  GST), trimmed to its first 8 minutes. One line per satellite with the concatenated 240-bit
  E1-B I/NAV pages, starting at WN 1251, TOW 277201 and 2 s apart.
- `OSNMA_MerkleTree_test_vectors_1.xml` and `OSNMA_PublicKey_test_vectors_PKID_1.xml`: the
  Merkle tree and public key of that scenario. They are test material only and unrelated to the
  operational Galileo keys.

The other files are real recordings:

- `pixel8pro_gal_inav.txt`: a GPSTest log file (see LOGGING.md) with the Galileo E1-B I/NAV
  messages (`GnssNavigationMessage` `TYPE_GAL_I`) a Pixel 8 Pro (Android 17) delivered over
  18 minutes on 31 October 2026, in the order received. The file header gives the GPSTest
  version, device, GNSS hardware year and Android version. Only the `Nav` lines of type 1537
  are kept: no measurements, locations or other data. It shows the device quirks described in
  OSNMA.md: the page shifted by 4 bits in the data, most pages missing, and no subframe
  numbers.
- `pocom4pro5g_gal_inav.txt`: a GPSTest log file with the 449 Galileo E1-B I/NAV messages
  (`TYPE_GAL_I`, type 1537) delivered by a POCO M4 Pro 5G (Xiaomi 21091116AG, MediaTek
  Dimensity 810 / MT6833, Android 13) on 24 December 2026 (from
  https://github.com/barbeau/gpstest/issues/910). It shows the MediaTek HAL byte-packing
  corruption of bytes 3, 7, 11, 13, 15, and 28 that is recovered via GF(2) CRC-24Q.
