Use inverse_satellite with web launcher icon generator:
https://romannurik.github.io/AndroidAssetStudio/icons-launcher.html#foreground.type=image&foreground.space.trim=1&foreground.space.pad=0.2&foreColor=rgba(96%2C%20125%2C%20139%2C%200)&backColor=rgb(197%2C%20202%2C%20233)&crop=0&backgroundShape=square&effects=shadow&name=ic_launcher

Trim
Padding 15%
Foreground transparent (to use SVG color #3F51B5)
Background color (#C5CAE9)
Scaling - Center
Shape - Square
Effect - Cast shadow

Generating Inkscape SVG with shadow:
 1. https://www.klaasnotfound.com/2016/09/12/creating-material-icons-with-long-shadows/ and https://graphicdesign.stackexchange.com/questions/77316/creating-icons-with-long-shadows-for-android
 2. Fix gradient non-stop issue by generating a "non-stop" version for import into Android Studio Image Asset adaptive icons - https://github.com/14v/svg-non-stop

## GNSS & SBAS Flag Master SVGs (`icons/flags/`)

Master SVG sources (`viewBox="0 0 240 130"`, matching the `24dp x 13dp` aspect ratio of `library/src/main/res/drawable/ic_flag_*.xml`) are stored in `icons/flags/`:
- `ic_flag_usa.svg` (GPS / WAAS)
- `ic_flag_russia.svg` (GLONASS / SDCM)
- `ic_flag_european_union.svg` (Galileo / EGNOS)
- `ic_flag_china.svg` (BeiDou / SNAS)
- `ic_flag_japan.svg` (QZSS / MSAS)
- `ic_flag_india.svg` (IRNSS / NavIC / GAGAN)
- `ic_flag_icao.svg` (SACCSA)
- `ic_flag_southpan.svg` (SouthPAN; high-resolution approved reference artwork in `SouthPANLogo-Cropped-Positive-CMYK.jpg`)
- `ic_flag_south_korea.svg` (KASS)
- `ic_flag_pakistan.svg` (Pak-SBAS)
- `ic_flag_african_union.svg` (ANGA)
- `ic_flag_algeria.svg` (A-SBAS)
- `ic_flag_united_kingdom.svg` (UK SBAS)
