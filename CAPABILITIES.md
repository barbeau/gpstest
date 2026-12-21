# GNSS capabilities

**GNSS capabilities** (in the navigation drawer, Help → GNSS capabilities) shows what
Android declares about the phone's GNSS chip next to what the phone actually delivered while
GPSTest ran. Android's declarations (`LocationManager.getGnssCapabilities()`) are often wrong, so
the comparison is the point of the screen.

The screen needs Android 14 (API 34) or newer, because the declared signals come from
`GnssCapabilities.getGnssSignalTypes()`; on older versions the Help list doesn't offer it. What
was seen is recorded there too, but kept per Android build, so after the update to Android 14 it
starts again like after any system update.

## What it shows

The **share button** in the title bar shares the whole screen as plain text, for an issue report
or a forum post instead of several screenshots (Android's share sheet also offers Copy): the same
rows, with the symbols of the legend (✓, +, !, ✗, –) instead of colors, and the legend at the end.

1. **The phone**: model, Android version and build, GNSS hardware name and year
   (`getGnssHardwareModelName()`, `getGnssYearOfHardware()`), and since when "seen" is collected.
   Some chips separate the parts of the hardware name with semicolons (Qualcomm:
   `qcom;MPSS.DE.7.0-…;`); they're shown separated by commas.
2. **Declared vs. seen**, one row per capability an app can check:

   | Capability | Declared (Android flag) | Seen when |
   |---|---|---|
   | Raw measurements | `hasMeasurements()` | measurements arrive |
   | Navigation messages | `hasNavigationMessages()` | messages arrive; the types are listed |
   | Galileo OSNMA possible | – | Galileo I/NAV pages arrive |
   | SBAS messages | – | `TYPE_SBS` messages arrive |
   | Carrier phase (ADR) | `hasAccumulatedDeltaRange()` | a measurement has a valid accumulated delta range |
   | AGC | – | automatic gain control levels arrive |
   | Antenna info | `hasAntennaInfo()` | antenna info arrived (its bands; Android gives one entry per band, so no antenna count) |
   | NMEA | – | NMEA sentences arrive |

   "–" means Android has no flag for it. Seen: ✓ in green. Seen although Android declares it as
   not supported: ✓ in blue, with "not declared". Declared but not seen yet: **!** in orange. Some things only show up in certain situations (e.g. carrier phase outdoors with a clear
   sky), so "not seen" doesn't always mean the phone can't.
3. **Signals**: per system, the bands the chip declares (`getGnssSignalTypes()`) next to the bands
   it tracked: declared and seen in green, seen but not declared as **+** in blue, declared but not
   seen yet as **!** in orange. The column **In fix** shows the bands the phone used in its fix at
   least once (e.g. "L1, L5"): tracked isn't the same as used, so this shows whether dual
   frequency is actually used for the position. A system without declared bands shows ✗ in the
   Declared column if the phone declares other signals (it leaves that system out, e.g. SBAS on a
   Samsung S25 Ultra), and "–" only if the phone declares no signals at all.
4. **Navigation messages by band**: for every band declared or tracked, the navigation message
   types sent on it (e.g. GPS L5 → L5 CNAV, Galileo E5a → F/NAV, BeiDou B1I → D1 and D2) and
   whether the phone delivered them. Android doesn't declare navigation messages per type, so
   there's no "declared" column. Galileo I/NAV is sent on E1 and E5b, and Android doesn't say on
   which band a page came, so it's listed for both. Bands without an Android message type (e.g.
   Galileo E6, BeiDou B2b and B3I) aren't listed. While no navigation message has arrived at all
   (e.g. on a phone that doesn't deliver them), the section is one line saying so instead of a
   "not seen" row per type.
5. **Declared only**: the capabilities apps can't check, one row each with ✓ or ✗: satellite
   positions from the chip and correlation vectors (both in the measurements, but only readable
   through system APIs), measurement corrections (and their kinds), low power mode, satellite
   blocklist, MS-based and MS-assisted assistance, scheduling, single fix, geofencing, periodic
   time injection, the power statistics, and on Android 17 whether the GNSS engine restarts after
   a power mode change.

A legend below the tables explains the colors: green ✓ seen, blue **+** seen although not
declared, orange **!** declared but not seen yet, gray ✗ not declared and not seen (or declared as not supported), and "–" for capabilities
Android has no flag for. At the bottom, a link opens the Known Android issues, and **Clear what was seen** (on the right)
starts "seen" again. In the dark theme, section titles and links use a light indigo, as the app's dark
indigo is hard to read on the dark background.

## Examples

What two phones reported (December 2026, Android 17, in Munich, so QZSS and IRNSS are low or
below the horizon and "not seen" there says little):

| | Google Pixel 8 Pro | Samsung Galaxy S25 Ultra (SM-S938B) |
|---|---|---|
| GNSS hardware | Broadcom BCM4776 (2020) | Qualcomm (2023) |
| Raw measurements | ✓ | ✓ |
| Navigation messages | ✓ GPS L1 C/A, Galileo I/NAV, GLONASS L1 C/A, BeiDou D1 | ✗ none, and not declared |
| Galileo OSNMA, Known Android issues | possible | not possible (no I/NAV pages) |
| SBAS messages from the phone | ✗ | ✗ |
| Carrier phase (ADR) | ✓ | ✗ not declared, not seen |
| Signals | GPS L1/L5, Galileo E1/E5a, GLONASS L1, BeiDou B1I/B2a (B1C declared, not seen) | GPS L1/L5, Galileo E1/E5a, GLONASS L1, BeiDou B1C/B1I/B2a, SBAS L1 (seen, not declared) |
| In fix | GPS L1/L5, Galileo E1/E5a, BeiDou B1I/B2a | GPS only L1 (L5 tracked), Galileo E1/E5a, BeiDou B1C/B1I/B2a |
| Power statistics | all kinds | only the total |

So the S25 Ultra tracks more signals, but gives apps no navigation messages and no carrier phase:
EGNOS on the SBAS card needs EDAS there, and OSNMA isn't possible.

## How it works

`SeenCapabilitiesTracker` (library) collects what the service receives: measurements, navigation
messages, NMEA, the satellite status and antenna info. It keeps it per Android build
(`Build.FINGERPRINT`), like the Known Android issues, so the screen has results right away and a
system update starts again. Like those, it's stored in its own preferences file
(`device_observations.xml`), which Android leaves out of backups and of the transfer to a new phone:
what one phone delivered says nothing about another. SBAS signals are sorted into L1 and L5 by
frequency, the same way as the declared ones. If Android reports new capabilities while the screen
is open (`ACTION_GNSS_CAPABILITIES_CHANGED`), the screen reads them again.

The screen is shown by `KnownIssuesActivity` (extra
`EXTRA_SCREEN = capabilities`), so GNSS keeps running while it's open and the screen comes back the
same way after Android ended the app. Code: `library/…/capabilities/SeenCapabilities.kt`,
`GPSTest/…/ui/knownissues/CapabilitiesScreen.kt`.
