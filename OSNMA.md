# Galileo OSNMA

GPSTest can verify Galileo Open Service Navigation Message Authentication
([OSNMA](https://www.gsc-europa.eu/galileo/services/galileo-open-service-navigation-message-authentication-osnma)).
OSNMA lets a receiver check that the ephemeris, clock and health data broadcast by Galileo
satellites really comes from Galileo and hasn't been forged by a spoofer.

GPSTest does all the cryptography on the phone, from the Galileo E1-B I/NAV navigation messages
that Android delivers to apps. The result is shown on the **Status** screen.

<img src="docs/osnma-pixel8pro.webp" alt="Galileo OSNMA card on a Pixel 8 Pro, expanded: 4 Galileo satellites authenticated">

*The expanded OSNMA card on a Pixel 8 Pro (Android 17): 4 Galileo satellites authenticated,
starting from the TESLA key of the previous session, with the shifted bit layout of this device
detected and the time checked against network time.*

![Galileo OSNMA card states in the dark theme (mockup)](docs/osnma-card-dark.png)

*Mockup of the card in the dark theme: expanded while authenticating (numbers from a Pixel 8 Pro),
expanded while the root key is still being collected, and the collapsed one-line states.*

![Status screen with the collapsed Galileo OSNMA card and sealed satellites (mockup)](docs/osnma-screen-dark.png)

*Mockup of the Status screen: the collapsed card with the number of authenticated and failing
satellites, and seals next to the Galileo satellites in the list (green: authenticated, red: a
tag failed in the last 10 minutes).*

## Requirements

- A device that provides Galileo navigation messages to apps (`GnssNavigationMessage` of type
  `TYPE_GAL_I`). Many don't. Check "Navigation Messages" under *What GNSS features does my
  device support?* in the [FAQ](FAQ.md). On Android 12 and up, the OSNMA card is shown whenever
  the device reports this capability (it then says "no data" until Galileo pages arrive). On older
  versions it appears once such messages arrive, and right away on later starts.
- Galileo satellites in view, ideally with a clear sky. Authentication starts after a few
  minutes of continuous reception.
- The correct time: within 15 seconds for all tags, within 165 seconds for slow MAC tags only.
  GPSTest uses Google TrustedTime (Google Play build) or Android's network time (Android 13 and
  later) where available, otherwise the device clock. See [Time check](#time-check).

## The Status card

| Field | Meaning |
| --- | --- |
| NMA status | Operational, Test or Don't use, as broadcast by Galileo. A ✓ means it was confirmed by a verified signature. |
| Public key | The ECDSA public key ID (PKID), its curve and where it came from: *built in*, *from signal*, *Merkle tree file* or *imported*. |
| TESLA chain | Chain ID, MAC function, tag size and time of the latest verified TESLA key. |
| Authenticated | Satellites whose current ephemeris, clock and health data is authenticated. That means at least 40 bits of MAC tags were verified on the data the satellite is broadcasting right now. |
| Failed tags | Satellites with a tag that failed verification in the last 10 minutes, with the count. |

The card is a single line by default: the main state chip and any warning chips next to it
(on narrow screens, chips that don't fit continue on a second line), the number of authenticated satellites (green seal) and of satellites with failed tags
(red seal), a spinner while authentication is in progress, and a chevron. Tap it to expand: a
sentence on the current state (with how long it usually takes while in progress), the fields
above, tag counts by type (CED, timing,
slow MAC), page counters (received, used, without time, not nominal, CRC errors), device parity,
subframe completeness, page timing, clock offset and the latest events. All fields are shown
from the start, with "Not known yet", "None yet" or the root key progress until they're filled
in, so the layout doesn't jump while authentication progresses.

### States

The card shows exactly one **main state** chip:

| Main state | Meaning |
| --- | --- |
| **NO DATA** (gray) | No Galileo pages yet, or no OSNMA data in them. |
| **IN PROGRESS** (amber) | Synchronizing with Galileo time, waiting for the public key, the TESLA root key or the first tags. A spinner shows that pages are arriving, with the expected time next to it (e.g. "~3 min"); the **Expected** row says what it's waiting for (see [Expected time](#expected-time)). |
| **AUTHENTICATED** (green) | At least one satellite's navigation data is authenticated. |
| **TIME NOT VERIFIED** (red) | The time is more than 165 s off; see below. |
| **DON'T USE** (red) | Galileo set the OSNMA status to "don't use". |
| **ALERT** (red) | An OSNMA alert message revoked all keys. |

Next to the main state chip, a chip is added for each **warning** that applies. They can occur in any
combination, and together with any main state:

| Warning | Meaning |
| --- | --- |
| **FAILED TAGS** (red) | A satellite's tag failed in the last 10 minutes. |
| **POOR RECEPTION** (amber) | Too many pages are missing, or they stopped arriving. |
| **SLOW MAC ONLY** (amber) | The time is 15 to 165 s off, so only slow MAC tags are used. |

In the code, these are `OsnmaMainState` and `OsnmaWarning` (`OsnmaCardState.kt`).

### Root key and pages

The expanded card always shows two small graphics, from the first page on:

- **TESLA root key**: a bar with one numbered segment per part of the root key (DSM-KROOT). The
  satellites broadcast the parts in their own order, and GPSTest collects them byte by byte across
  satellites, so the parts fill where they belong, in any order, and can be partly received. Until
  part 1, which tells how many parts there are, arrives, the current 8 are assumed. Once the root
  key is known, the bar is full and the row says where it came from: built in, the previous
  session, or the signal.
- **Pages of the current subframe**, under **Subframes**: one line per satellite sending OSNMA,
  with the 15 pages of the current 30 s subframe, placed by time (the same two seconds in each
  column for every satellite). Filled: received; red outline: missing, i.e. the phone didn't
  deliver it; red, filled: it arrived but couldn't be used, because it failed the CRC or its time
  wasn't certain; dot: before the satellite was
  received at all (it rose or came into view during the subframe), which doesn't count as
  missing; gray: still to come. Only pages with OSNMA data are shown, as only those are used.

The **Authenticated** row also says when other satellites vouched for one
(cross-authentication): each satellite's OSNMA data carries tags for its own navigation data and
for other satellites'. "E06 (by E31)" means E06 was authenticated only by tags that E31 sent,
"E23 (also by E05)" by its own and E05's. So a satellite can be authenticated without any
OSNMA data of its own, and without a line in the page grid.

<img src="docs/osnma-pixel8pro-in-progress.webp" alt="Galileo OSNMA card on a Pixel 8 Pro, expanded, in progress: root key from the previous session, waiting for the first tags, page grid of four satellites">

*In progress on a Pixel 8 Pro: the root key comes from the previous session, so all its parts
are filled, but the first tags take longer than usual as only 2 of 10 subframes completed. In the
grid, E02 rose during the subframe (dots), and E36 delivered only a few pages.*

<img src="docs/osnma-pixel8pro-cross-auth.webp" alt="The same Galileo OSNMA card a minute later: 5 satellites authenticated, three of them only by other satellites' tags">

*A minute later: 5 satellites authenticated. E11, E12 and E28 have no line in the grid, as they
send no OSNMA data the phone delivered; they were authenticated by the tags of E04 and E10.*

### Satellite list and sky view

Galileo satellites are marked in the satellite list on the Status screen (next to the flag) and in
the sky view (at the upper right of the triangle):

- **Green seal with a check mark**: the satellite's ephemeris, clock and health data is
  authenticated.
- **Red seal with an exclamation mark**: a tag of this satellite failed in the last 10 minutes.

Both are also explained in the sky view's legend.

### Warning notification

When a tag fails, GPSTest posts a notification ("Galileo authentication failed") naming the
satellites, at most once every 10 minutes. It has its own notification channel, *Galileo OSNMA
warnings*, so it can be turned off in Android's notification settings without affecting the
tracking notification.

### Red and amber states

- **FAILED TAGS**: a MAC tag didn't match the received navigation data. This can be caused by
  corrupted data or timing problems, but also by spoofing. Treat data from those satellites as
  untrusted.
- **TIME NOT VERIFIED**: the time differs from the Galileo time in the signal by more than
  165 s. OSNMA can't detect replayed or delayed signals without an independent time source, so
  no tags are used until that's fixed. Check the date and time settings. Between 15 and 165 s,
  only slow MAC tags are used: the main chip stays green, a **SLOW MAC ONLY** chip is added, and
  the details have an amber note. See [Time check](#time-check).
- **DON'T USE**: Galileo has set the OSNMA status to "don't use". Nothing is authenticated
  until that changes.
- **POOR RECEPTION** (amber chip and hint in the details): Galileo pages arrive, but fewer than half of the 30-second subframes
  are complete, or the pages stopped while tracking. Each satellite's authentication data needs
  all 15 pages of a subframe, so authentication becomes slow or stops. This is usually the chip
  saving power (duty cycling) or tracking only the E1 pilot signal, which carries no data. Keep
  **Force full GNSS measurements** on (Android 12 and later), keep the screen on, and give the
  phone a clear view of the sky. The share of complete subframes is shown in the details.
- **ALERT**: an authenticated OSNMA Alert Message was received. All keys, including the built-in
  Merkle tree root, are no longer trusted. Import new key material from the GSC to resume.

## Keys

OSNMA needs the Galileo ECDSA public key to verify the TESLA root key. Nothing has to be set up:

1. **Built in.** GPSTest ships with the current Galileo public key (PKID 2) and the Merkle tree
   root. The key is only used after its Merkle tree path is checked against the root, so
   authentication starts within minutes of the first fix.
2. **From the signal.** When Galileo introduces a new key, it broadcasts it every 6 hours (at 00,
   06, 12 and 18 h Galileo time). GPSTest verifies it against the Merkle tree root and stores it,
   so new keys are picked up without an app update.
3. **Imported (optional).** Only needed if the Merkle tree itself changes, or after an alert
   message. Download the files from the
   [European GNSS Service Centre](https://www.gsc-europa.eu/gsc-products/OSNMA/PKI) (free
   registration) and import one under **Settings > Galileo OSNMA > Import OSNMA public key or
   Merkle tree**. Supported files:
   - `OSNMA_MerkleTree_*.xml`: replaces the Merkle tree root. The public key it contains is
     verified against that root before use.
   - `OSNMA_PublicKey_*.xml`
   - `OSNMA_PublicKey_*.crt` or a PEM public key. The PKID is taken from the file name
     (`…PKID_2…`).

**Forget OSNMA keys** deletes the stored public keys, any imported Merkle tree, the saved TESLA
key and the saved parts of the TESLA root key. The built-in key stays.
**Authenticate Galileo navigation data** turns the feature off.

### Time check

TESLA keys are published 30 s after the tags they protect, so a spoofer that can delay the
signal could forge tags if the receiver relied only on the signal for the time. OSNMA therefore
requires the receiver to know Galileo time on its own (OSNMA Receiver Guidelines, sections 2.1
and 5.3.1). Each time a page carries its own time stamp, GPSTest compares it with a reference
time, the first available of:

- **Google TrustedTime** (Google Play build only): Google Play services' time, synchronized with
  Google's time servers and independent of GNSS. The **Clock offset** row says "(Google
  TrustedTime)".
- **Network time** (Android 13 and later, when the phone has synchronized with a time server).
  It's independent of GNSS.
- Otherwise the **device clock**. Some phones set it from GNSS, so it isn't fully independent:
  the **Clock offset** row says "(device clock, which may be set from GNSS)".

| Difference | Tags used |
| --- | --- |
| Up to 15 s | All |
| 15 to 165 s | Slow MAC only (ADKD 12, checked with a key sent 5 minutes later) |
| More than 165 s, or not known yet | None (TESLA keys are still verified) |

When the check gets stricter, what was authenticated with tags no longer allowed is dropped.
Until the first time stamp arrives (within 30 s of reception), no tags are used.

## What is verified

GPSTest follows the
[OSNMA SIS ICD v1.1](https://www.gsc-europa.eu/sites/default/files/sites/all/files/Galileo_OSNMA_SIS_ICD_v1.1.pdf)
and the OSNMA Receiver Guidelines:

- I/NAV page CRC (CRC-24Q)
- DSM-PKR: public keys against the Merkle tree root
- DSM-KROOT: ECDSA P-256/SHA-256 or P-521/SHA-512 signature of the TESLA root key
- TESLA key chain (SHA-256 or SHA3-256), MACSEQ and the MAC look-up table
- MAC tags (HMAC-SHA-256 or CMAC-AES) for ADKD 0 (ephemeris, clock and health), ADKD 4
  (timing parameters) and ADKD 12 (slow MAC)
- Chain renewal and revocation, public key renewal and revocation, alert messages

The engine is in `library/src/main/java/com/android/gpstest/library/osnma`. It's pure Kotlin
without Android or third-party dependencies, and is modelled on the
[galileo-osnma](https://github.com/daniestevez/galileo-osnma) Rust library. It produces the
same results as galileo-osnma, tag for tag, on all
[GSC OSNMA test vector](https://www.gsc-europa.eu/support-to-developers/osnma-test-vectors)
scenarios and on a real receiver recording. The unit tests in
`library/src/test/java/com/android/gpstest/library/osnma` run on a trimmed test vector and on
Galileo messages recorded on a Pixel 8 Pro, a Pixel 10 Pro XL, a Pixel 11 Pro and a POCO M4 Pro 5G
(see *Device quirks*):

```
./gradlew :library:testDebugUnitTest --tests "com.android.gpstest.library.osnma.*"
```

## Limitations

- **Only the navigation messages are authenticated.** GPSTest can't tell whether the device's
  own position fix used authenticated data. The chipset computes the fix independently.
- **Time comes from the signal.** Android doesn't provide the Galileo time of each page, so
  GPSTest reads it from the I/NAV words and the arrival times. It's checked against an
  independent time where possible (see [Time check](#time-check)). Like any OSNMA receiver
  without a secure time source, it can't detect all replay or delay attacks.
- **Data must be complete.** A satellite is only authenticated once all the words covered by
  its tags have been received, so weak or intermittent signals can delay it.
- **Devices that skip the CRC bits.** If the CRC fails on practically every page with a zero CRC
  field while the device says they passed its parity check, GPSTest assumes the device doesn't fill
  in the CRC bits, uses the device's check instead and says so in the details. Some devices mark
  every page as passed, damaged or not, so this fallback is only used when no page at all passes
  the CRC and the CRC bits are zero.

## Speeding things up

OSNMA was designed for receivers that see every page. Phones often don't, so GPSTest uses the
OSNMA messages page by page instead of waiting for complete 30 s subframes:

- **TESLA root key assembled across satellites, with header inference and early verification.**
  All satellites broadcast the same DSM-KROOT message. Each of its bytes needs to arrive only once,
  from any satellite and any repetition. If a satellite's DSM header (page 1) is missing, GPSTest
  infers its block ID from the same satellite's adjacent subframe (up to 30 s back or ahead) once
  the other satellites agree on the DSM ID. Unverified inferred bytes are never saved between
  sessions and are dropped if verification fails. Verification starts as soon as all bytes through
  the ECDSA signature have arrived, without waiting for the trailing padding bytes; padding
  received at verification time is checked before acceptance, and late trailing padding bytes
  arriving afterward are validated against the expected padding with a warning on mismatch.
  Incomplete DSM buffers expire after 1 hour for DSM-KROOT and 13 hours for DSM-PKR, with their
  start time persisted across sessions.
- **TESLA keys from several satellites, with 16-bit key search.** All satellites transmit the same
  TESLA key in a subframe, so it's put together from the pages of any of them. When a subframe ends
  with a single key page missing across all satellites and that page carries at most 16 bits of the
  key (page 10 or page 14 for a 128-bit key with 40-bit tags), GPSTest exhaustively searches those
  bits against the latest verified key up to 2 subframes back (up to 65,536 candidates and 1–2
  hashes each; tens of milliseconds with SHA-256, longer with SHA3-256). When keys of some
  subframes are missing, they're derived from the next verified key, so those subframes' tags
  aren't lost.
- **Tags from partial MACK messages.** Each tag is checked as soon as its own pages have arrived.
  The MACSEQ, which protects the flexible tags, sits entirely on page 1 for 40-bit tags, so it is
  verified whenever page 1 and the flexible Tag-Info pages arrive even if page 0 is missing;
  without it, flexible tags are skipped. Fixed tags are checked against the MAC look-up table as
  usual.
- **Reed-Solomon CED recovery (WT 17-20).** Galileo satellites broadcast Reed-Solomon parity words
  (I/NAV word types 17 to 20, OS SIS ICD Annex B) covering the clock and ephemeris data (word types
  1 to 4). When any four words from the same IOD epoch arrive for a satellite, GPSTest decodes the
  shortened RS(255, 195) erasures to recover the missing word types 1 to 4, letting ADKD 0 and
  ADKD 12 tags verify earlier under page loss.
- **Warm start.** The last verified TESLA key is saved. On the next start, new keys are verified
  by hashing back to it, so authentication can start within about a minute, without waiting for
  the root key. This works for up to a year after the saved key, as long as the same chain is in
  force. Hashing back to a key that old takes up to a second or two on a phone, so for a key
  more than a day old it's done right away for the first new key, but after a failed attempt
  (for example a key with a wrong bit) only retried once a minute.
  The saved key is dropped as soon as the signal shows a different chain in force, a revoked
  chain or key, an alert message, or a "don't use" status, and when keys are forgotten in the
  settings. The details then show the TESLA chain as "(from the previous session)". If the
  root key from the signal arrives, it takes over.
- **Built-in TESLA root key.** GPSTest also ships with a signed root key message (DSM-KROOT) of
  the chain in force, so even the very first session can start without receiving it. It's
  checked like one from the signal: its ECDSA signature must verify with the built-in public
  key, and the same rules as for the warm start drop it. The details then show "(built-in root
  key)". When the chain changes, the app simply falls back to the signal until the built-in
  message is updated. Each root key GPSTest verifies is written to Logcat ("Verified
  DSM-KROOT") and, with OSNMA file logging on, to the CSV file (see [LOGGING.md](LOGGING.md)),
  so it can be built into a later version (`GalileoKeys.kt`).
- **Root key parts kept between sessions.** The parts of the TESLA root key (DSM-KROOT) and of
  public key messages received so far are saved every minute and when tracking stops (and cleared
  when stale entries expire). The next session continues collecting where the last one stopped,
  which matters on phones that miss most pages. Saved incomplete entries carry their first-seen
  time so the 1-hour (DSM-KROOT) and 13-hour (DSM-PKR) expiry limits span sessions, with a 3-day
  fallback limit on the stored snapshot. They can't do harm: a message is only used once its
  signature or Merkle tree path checks out, and if the check fails, the saved parts are dropped
  and the message is collected again from the signal.

On the GSC test data with pages dropped at random, authentication still works when most pages
are missing (24 satellites at 30 % loss, 17 satellites at 70 % loss), where complete subframes
practically never occur. Pages whose timing is ambiguous aren't used for OSNMA data, so a page
in the wrong slot can't make a tag fail.

## Expected time

While authentication is in progress, the card estimates when the first satellite will be
authenticated, from what it's waiting for and how fast the data arrives (measured in Galileo time):

| Waiting for | Estimate |
| --- | --- |
| Public key | No time: a new one is only broadcast every 6 hours. Normally the built-in key makes this instant. |
| TESLA root key | The missing parts divided by the rate at which parts arrived so far, measured up to now (so it grows while none arrive), plus about 30 s for the first tags, as the tags collected meanwhile are checked right away. Until the root key says how many parts it has, the current 8 are assumed. "In a few minutes" until two parts have arrived. |
| First tags | About 90 s with all pages (a tag can only be checked with the key sent in the next subframe), longer with missing pages, counting down. |

When it takes much longer than that (no new part for four times the usual interval, no measurable
rate after 10 minutes, or the tags' time has passed), the card says "Taking longer than usual"
instead of a time; usually the **POOR RECEPTION** chip explains why. With the logs in the unit tests,
the Pixel 10 Pro XL was predicted to authenticate within about a minute of when it did.

The **Expected** row is always shown: "Not known yet" before there's data for an estimate,
"Done" once a satellite is authenticated, and "Not possible right now" when Galileo says "don't
use", after an alert, or when the time can't be verified.

## Device quirks

Real phones don't always deliver Galileo I/NAV pages the way the Android documentation
describes. GPSTest detects and works around these differences. Each one is shown in the
expanded card.

The unit tests replay logs from four phones (Galileo I/NAV messages only):

| | Pixel 8 Pro | Pixel 10 Pro XL | Pixel 11 Pro | POCO M4 Pro 5G |
| --- | --- | --- | --- | --- |
| GNSS chip | GNSS hardware year 2020 | Samsung (S.LSI SPOTNAV) | MediaTek (MNL) | MediaTek Dimensity 810 (MT6833) |
| Log | 18 min, GPSTest | 88 min, GnssLogger | 31 min, GnssLogger | 16 min, GPSTest |
| Bit layout | Shifted by 4 bits | As documented | As documented | Repacked bytes 3, 7, 11, 13, 15, 28 (CRC-recovered) |
| Message ID | Subframe number, -1 for a third of the pages | 1 to 30, not the subframe number | Subframe number, by the page's end | Subframe number, incremented at slot 13 |
| Pages delivered twice | No | No | Every third page, others at times | No |
| Result | TESLA root key still incomplete, nothing fails | Root key from the signal, 6 satellites authenticated | Root key from the signal, 4 satellites authenticated | All 449 pages recovered; TESLA keys verified with built-in root key, nothing fails |

In all four logs, no tag fails and every page passes the CRC.

### Bit layout of `TYPE_GAL_I` data

The
[`GnssNavigationMessage`](https://developer.android.com/reference/android/location/GnssNavigationMessage)
documentation says that a Galileo I/NAV page (2 x 114 bits, sync and tail removed) is packed
into 29 bytes, MSB first, with the 4 unused bits at the end ("skip B229-B232"):

```
documented:  [ 228 page bits ............................. ][ 4 unused ]
Pixel 8 Pro: [ 4 unused ][ 228 page bits ............................. ]
```

A Pixel 8 Pro (Android 17) puts the 4 unused bits at the start instead, so the whole page is
shifted by 4 bits. Read the documented way, almost every field is garbage: the CRC fails, most
pages look "not nominal", and the word type and time stamps decode to nonsense (for example a
week number of 2904 instead of 1418). Read with the 4-bit offset, every page in a recorded log
was nominal and passed the CRC. Reported to Google as
[issue 580675649](https://issuetracker.google.com/issues/580675649).

A POCO M4 Pro 5G (Xiaomi 21091116AG, MediaTek Dimensity 810 / MT6833, Android 13) exhibits a
deterministic HAL byte-packing bug: bytes 3, 7 and 11 are shifted left by 2 bits (losing their top
2 bits), byte 13 is overwritten with original byte 15, byte 15 is zeroed, and byte 28 is shifted
right by 4 bits. Because the 24-bit CRC-24Q is intact and linear over GF(2), the 24×14 syndrome
matrix for the 14 fixed lost bit positions has full rank 14, so all 14 bits are uniquely
reconstructed in O(1) time while keeping 10 bits of residual CRC-24Q integrity checking, SSP and
`submessageId` word-type validation, time-stamp outlier rejection, and full cryptographic OSNMA
verification on top. Reported as
[issue #910](https://github.com/barbeau/gpstest/issues/910).

`InavLayoutDetector` checks each message against the direct layouts first (documented and 4-bit
shifted) and, if neither passes the CRC, against the MediaTek CRC-recovered layout. Once a few
pages pass with one layout and none with the others, that layout is adopted. The **Data layout**
row in the details shows the result ("As documented", "Shifted by 4 bits (device specific)", or
"Recovered via CRC (device specific)").

On the Pixel 8 Pro, `getMessageId()` was the subframe number, or -1 for about a third of the
pages, and `getSubmessageId()` held the word type, which matches the documentation for
`submessage_id` ("the word type"). The Pixel 10 Pro XL, Pixel 11 Pro and POCO M4 Pro 5G also put
the word type there.

### Page halves paired the wrong way

A nominal page is an even page part followed by an odd page part. If a device reports the odd
part of one page together with the even part of the next, GPSTest rejoins the halves of two
consecutive messages from the same satellite, and keeps the result only if the CRC passes. The
**rejoined** count in the page counters shows how often this happened.

### Pages delivered twice

The Pixel 11 Pro delivers many Galileo pages twice in a row, with the same bits: always the
pages in slots 0, 3, 6, 9 and 12 of a subframe (every third page), and at times the others too
(54 % of the pages in the test log). A page with the same bits as the satellite's previous one,
less than 2 s (one page) after it, is dropped. A new page can't arrive that soon and always
differs in its time, word type or OSNMA bits. The **repeated** count in the page counters shows
how many were dropped. Reported to Google as [issue 583449761](https://issuetracker.google.com/issues/583449761).

### Missing pages

Phones often deliver only part of the pages: the chip saves power (duty cycling) or tracks the E1
pilot signal, which carries no data. The Pixel 8 Pro log contained only 6 to 29 % of each Galileo
satellite's pages, even with full tracking requested (reported to Google as [issue
580885286](https://issuetracker.google.com/issues/580885286)). With complete subframes only,
authentication couldn't complete at such rates; with the page-by-page processing above it can, but
it takes longer, mostly until all parts of the TESLA root key have been received once. The
**Subframes** row shows how many subframes were complete (the share once there are 20, as fewer would
make it jump around), and the card shows a hint when fewer than half are. Authentication doesn't
need complete subframes, so it can succeed while that row still shows few. Turning on **Force full GNSS measurements**, both in GPSTest's settings and in Android's
developer options, and keeping the screen on can help.

### Time of each page

Android doesn't say when a page was transmitted. GPSTest takes the Galileo time from the words
that carry it (word types 0, 5 and 6) and places other pages in the slot their word type occupies
in the fixed E1-B subframe sequence. This tolerates delivery delays of several seconds. Pages
that fail the CRC are never used for timing. The **Page timing** and **Clock offset** rows show
how this is going.

On devices that provide raw GNSS measurements, the receiver's own clock (`GnssClock`, Android 10
and later) gives the GNSS time at a known moment. GPSTest then estimates each page's time from
its arrival, without waiting for the first time stamp in the data, and only uses the word type
to settle on the exact slot. **Page timing** then says "From the receiver clock". Otherwise
it says why the receiver clock isn't used, for example "the chip doesn't report the GNSS time"
(no `FullBiasNanos`) or "the chip's GNSS time is still uncertain" (more than 1 ms). The Galileo
time read from the signal is still compared with the reference time (see [Time check](#time-check)).

`getMessageId()` should be the subframe number (1 to 24) of a Galileo I/NAV page. GPSTest only
uses it once it agrees with the time stamps in the data, which settles pages whose word type
fits several slots. The Pixel 11 Pro numbers each page by the subframe it *ends* in, so the
last page of a subframe (slot 14) carries the next subframe's number (reported to Google as
[issue 583431466](https://issuetracker.google.com/issues/583431466)), and the POCO M4 Pro 5G
increments one page earlier at slot 13; GPSTest also considers the previous subframe for slots 13
and 14. The Pixel 10 Pro XL reports numbers from 1 to 30 that don't match the subframes, so
they're not used there (reported as [issue 583449762](https://issuetracker.google.com/issues/583449762)). Numbers above
24 can't be a subframe and count as not matching; -1 and 0 mean "unknown" and aren't counted.
The IDs are used while no more than 1 in 10 of the matching ones is wrong.

### Known Android issues screen

**Known Android issues** (in the Help list) shows which of
these bugs the phone has. The checks run on the messages the phone delivers while GPSTest runs, so the
result is for this phone and this Android build, not from a list of devices:

| Issue | Detected when | Ruled out after |
| --- | --- | --- |
| [580675649](https://issuetracker.google.com/issues/580675649) Pages shifted by 4 bits | the layout detection finds the shifted layout | another layout is detected |
| [GPSTest 910](https://github.com/barbeau/gpstest/issues/910) (not reported to Google yet) Pages with moved and lost bits | the layout detection finds the repacked layout (MediaTek Dimensity 810), whose 14 lost bits are recovered from the CRC | another layout is detected |
| [580885286](https://issuetracker.google.com/issues/580885286) Many pages missing | fewer than half of at least 10 subframes are complete ("likely": poor reception looks the same). Only subframes that have ended count: a subframe ends 10 s after its last page is due, going by the newest page time at least two satellites have reached (so one misplaced page can't end it early), and last pages that arrive a little late still count | at least half are complete. This rules it out for good on this build, also if a session with poor reception looks like it before or later |
| [583449761](https://issuetracker.google.com/issues/583449761) Pages delivered twice | 3 or more repeats were dropped | 300 pages with fewer than 3 repeats (fewer are shown with their count, as chance) |
| [583431466](https://issuetracker.google.com/issues/583431466) Last page with the next subframe's number | 3 or more last pages of a subframe carried the next one: pages with their own time (word types 0 and 5 can be the last page) and pages placed with certainty by their number; an estimate of a page that has its own time doesn't count | 10 last pages without. Not possible on phones whose message IDs aren't subframe numbers (the issue below), which the screen says |
| [583449762](https://issuetracker.google.com/issues/583449762) Message IDs aren't subframe numbers | of at least 10 IDs, more than 1 wrong per 10 that match the page's time (the same rule as for using them); IDs above 24 count as wrong | 10 IDs that match |

A second section covers the messages of GPS, BeiDou and GLONASS (`NavMessageChecks`). GPSTest doesn't decode these, but other apps do. Android's documentation: [GnssNavigationMessage](https://developer.android.com/reference/android/location/GnssNavigationMessage).

| Issue | Detected when | Ruled out after | Seen on |
| --- | --- | --- | --- |
| [601265741](https://issuetracker.google.com/issues/601265741) Missing data marked as correct | 3 or more GPS or BeiDou messages are marked "parity passed" but contain `0x0BADC0DE` in place of a word | 300 complete GPS or BeiDou messages marked "parity passed" | Pixel 8 Pro: 151 of 665 BeiDou and 12 of 440 GPS messages |
| [601492757](https://issuetracker.google.com/issues/601492757) GPS words with bits turned over | 3 or more messages pass the parity check only after undoing a change of the phone. The satellite inverts the data bits of a word if the previous one ended with a 1; phones deliver the words as sent (Pixel 10 Pro XL), with the data bits turned back (Pixel 11 Pro), or with the parity bits turned over as well (Pixel 8 Pro). The documentation doesn't say which form is right | 10 messages that show the difference (those that pass in every form, or in none, don't count) | Pixel 8 Pro, Pixel 11 Pro |
| [601492758](https://issuetracker.google.com/issues/601492758) GPS message IDs out of range | 3 or more IDs of subframes 4 and 5 are outside of 1 to 25 | 10 IDs | Pixel 10 Pro XL: 439 of 760. All 760 IDs are the first 6 data bits after the two bits of the data ID in word 3 (the satellite ID, e.g. 57 for page 6 of subframe 4), also when the word arrives inverted: then the ID is 63 minus it |
| [583449761](https://issuetracker.google.com/issues/583449761) (reported for Galileo) Messages delivered twice | 3 or more messages are the same as the satellite's previous one, with the same IDs and less than 15 s after it (a GLONASS satellite sends the same string again every 30 s) | 300 messages | Pixel 11 Pro: GPS 47 of 370, BeiDou 44 of 353, GLONASS 476 of 1,344 |

Until there's enough data an issue shows "Not checked yet". The layout issues need pages in the
current session: after tracking stopped, the layout is kept but isn't a new result, so the screen
shows the earlier sessions' result then. The results are kept per Android
build (`Build.FINGERPRINT`): an issue seen once stays "Detected" on that build (except missing
pages, which poor reception can look like, see the table). After a system
update it shows "Seen before update" until it's seen or ruled out on the new build, so the
screen also tells whether an update fixed it. The screen lists the phone and its Android build,
so a screenshot can go straight into an issue report. With Galileo OSNMA turned off in
Settings, nothing new is checked; the screen says so, and tapping the notice opens Settings.

The results are stored in their own preferences file (`device_observations.xml`), which Android
leaves out of cloud backups and of the transfer to a new phone (`res/xml/backup_rules.xml`,
`data_extraction_rules.xml`): they describe this phone, and restored on another one they would
show up there as "Seen before update".

GNSS keeps running while the screen is open (the main screen normally stops it when it goes to
the background, unless "run in background" is on), so the checks continue and the results
update live. Leaving the app from the screen stops GNSS as leaving the main screen does, and
coming back starts it again, but only if it was on before (also with "Auto-start GNSS" off). If
Android ended the main screen while this one was open (e.g. with "Don't keep activities"), the
screen stops GNSS itself on leaving, like the notification's stop button (not when the main
screen is already in front, e.g. after switching to it in the recent apps). Either way the app
notes that GNSS was stopped this way, so coming back restarts it even if Android ended the app
in between; the note is stored in the same device-local file as the results, which isn't backed
up or moved to another phone.

Coming back without the main screen, this screen hands over to it, which opens the screen again
on top. That request stays inside the app (not an intent extra), so other apps can't use the
main screen to open it.

The unit tests (`KnownIssuesTest`) replay the logs recorded on the Pixel 8 Pro, 10 Pro XL, 11
Pro and POCO M4 Pro 5G (in `library/src/test/resources/osnma`), and each shows the issues it was reported for.
`NavMessageChecksTest` does the same with GPS, BeiDou and GLONASS messages of the three Pixels (in
`library/src/test/resources/nav`).

## Logging

GPSTest can write the OSNMA result to its CSV log file (off by default). The format is described
in [LOGGING.md](LOGGING.md).
