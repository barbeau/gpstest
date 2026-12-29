/*
 * Copyright (C) 2016-2019 Sean J. Barbeau
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.gpstest.library.util;

import android.location.GnssAntennaInfo;
import android.os.Build;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import com.android.gpstest.library.model.SatelliteStatus;

public class CarrierFreqUtils {

    /**
     * An unknown carrier frequency that doesn't match any known frequencies
     */
    public static final String CF_UNKNOWN = "unknown";
    /**
     * Carrier frequencies aren't supported by the device for this signal
     */
    public static final String CF_UNSUPPORTED = "unsupported";

    static final double CF_TOLERANCE_MHZ = 1d;

    /**
     * Narrower tolerance (50 kHz) for GLONASS G1a CDMA (1600.995 MHz), which sits inside the
     * GLONASS L1 FDMA band (1598.0625 to 1605.375 MHz), 0.12 MHz above FDMA channel k = -2
     * (1600.875 MHz) and 0.4425 MHz below FDMA channel k = -1 (1601.4375 MHz).
     */
    static final double CF_TOLERANCE_GLONASS_G1A_MHZ = 0.05d;

    /**
     * Returns the label that should be displayed for a given GNSS constellation, svid, and carrier
     * frequency in MHz (disambiguated using signal code type on Android 17 / API 37+), or
     * "unsupported" / "unknown" if unavailable
     *
     * @param status Satellite signal to get the carrier frequency label for
     * @return the label that should be displayed for a given GNSS constellation, svid, and carrier
     * frequency in MHz, "unsupported" if CF aren't supported on this device, or "unknown" if no carrier frequency label is found
     */
    public static String getCarrierFrequencyLabel(SatelliteStatus status) {
        return getCarrierFrequencyLabel(status, Build.VERSION.SDK_INT);
    }

    /**
     * Returns the label that should be displayed for a given GNSS constellation, svid, carrier
     * frequency in MHz, and (when supported on {@code sdkInt} >= API 37) signal code type
     *
     * @param status Satellite signal to get the carrier frequency label for
     * @param sdkInt Android API level used to check carrier frequency and code type support
     * @return the carrier frequency label, "unsupported" if CF aren't supported, or "unknown" if no label matches
     */
    public static String getCarrierFrequencyLabel(SatelliteStatus status, int sdkInt) {
        if (!SatelliteUtils.isCfSupported(sdkInt) || !status.getHasCarrierFrequency()) {
            return CF_UNSUPPORTED;
        }
        double cfMhz = MathUtils.toMhz(status.getCarrierFrequencyHz());
        int svid = status.getSvid();
        String codeType = (SatelliteUtils.isCodeTypeSupported(sdkInt) && status.getHasCodeType())
                ? status.getCodeType()
                : null;

        switch (status.getGnssType()) {
            case NAVSTAR:
                return getNavstarCF(cfMhz, codeType);
            case GLONASS:
                return getGlonassCf(cfMhz);
            case BEIDOU:
                return getBeidoucCf(cfMhz);
            case QZSS:
                return getQzssCf(cfMhz, codeType);
            case GALILEO:
                return getGalileoCf(cfMhz);
            case IRNSS:
                if (SatelliteUtils.isCodeTypeSupported(sdkInt)
                        && status.isDisambiguatedIrnssL1()) {
                    return "L1";
                }
                return getIrnssCf(cfMhz, codeType);
            case SBAS:
                return getSbasCf(svid, cfMhz);
            case UNKNOWN:
                break;
            default:
                break;
        }
        // Unknown carrier frequency for given constellation and svid
        return CF_UNKNOWN;
    }

    /**
     * Returns carrier frequency labels for the U.S. GPS NAVSTAR carrier frequencies
     * @param carrierFrequencyMhz carrier frequency in MHz
     * @return carrier frequency label
     */
    public static String getNavstarCF(double carrierFrequencyMhz) {
        return getNavstarCF(carrierFrequencyMhz, null);
    }

    /**
     * Returns carrier frequency labels for the U.S. GPS NAVSTAR carrier frequencies, using the
     * optional RINEX 4.00 / {@code GnssStatus.getCodeType(int)} {@code codeType} to disambiguate
     * {@code L1} (L1 C/A) from {@code L1C} at 1575.42 MHz (#690)
     *
     * @param carrierFrequencyMhz carrier frequency in MHz
     * @param codeType optional signal code type (e.g., "C" for L1 C/A; "S", "L", or "X" for L1C)
     * @return carrier frequency label
     */
    public static String getNavstarCF(double carrierFrequencyMhz, @Nullable String codeType) {
        if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1575.42, CF_TOLERANCE_MHZ)) {
            return isL1cCodeType(codeType) ? "L1C" : "L1";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1227.6, CF_TOLERANCE_MHZ)) {
            return "L2";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1381.05, CF_TOLERANCE_MHZ)) {
            return "L3";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1379.913, CF_TOLERANCE_MHZ)) {
            return "L4";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1176.45, CF_TOLERANCE_MHZ)) {
            return "L5";
        } else {
            return CF_UNKNOWN;
        }
    }

    /**
     * Returns carrier frequency labels for the Russia GLONASS carrier frequencies
     * @param carrierFrequencyMhz carrier frequency in MHz
     * @return carrier frequency label
     */
    public static String getGlonassCf(double carrierFrequencyMhz) {
        if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1600.995, CF_TOLERANCE_GLONASS_G1A_MHZ)) {
            // Check G1a CDMA (1600.995 MHz per RINEX v4.01) before L1 FDMA range - #659
            return "G1a";
        } else if (carrierFrequencyMhz >= 1598.0 && carrierFrequencyMhz <= 1606.0) {
            // Actual range is 1598.0625 MHz to 1605.375, but allow padding for float comparisons - #103
            return "L1";
        } else if (carrierFrequencyMhz >= 1242.0 && carrierFrequencyMhz <= 1249.0) {
            // Actual range is 1242.9375 MHz to 1248.625, but allow padding for float comparisons - #103
            return "L2";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1207.14, CF_TOLERANCE_MHZ)) {
            // Exact range is unclear - appears to be 1202.025 - 1207.14 - #103
            return "L3";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1176.45, CF_TOLERANCE_MHZ)) {
            return "L5";
        } else {
            return CF_UNKNOWN;
        }
    }

    /**
     * Returns carrier frequency labels for the Chinese Beidou carrier frequencies
     * @param carrierFrequencyMhz carrier frequency in MHz
     * @return carrier frequency label
     */
    public static String getBeidoucCf(double carrierFrequencyMhz) {
        if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1561.098, CF_TOLERANCE_MHZ)) {
            return "B1I";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1575.42, CF_TOLERANCE_MHZ)) {
            return "B1C";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1176.45, CF_TOLERANCE_MHZ)) {
            return "B2a";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1207.14, CF_TOLERANCE_MHZ)) {
            return "B2b";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1268.52, CF_TOLERANCE_MHZ)) {
            return "B3I";
        } else {
            return CF_UNKNOWN;
        }
    }

    /**
     * Returns carrier frequency labels for the Japanese QZSS carrier frequencies
     * @param carrierFrequencyMhz carrier frequency in MHz
     * @return carrier frequency label
     */
    public static String getQzssCf(double carrierFrequencyMhz) {
        return getQzssCf(carrierFrequencyMhz, null);
    }

    /**
     * Returns carrier frequency labels for the Japanese QZSS carrier frequencies, using the
     * optional RINEX 4.00 / {@code GnssStatus.getCodeType(int)} {@code codeType} to disambiguate
     * {@code L1} (L1 C/A) from {@code L1C} at 1575.42 MHz (#690)
     *
     * @param carrierFrequencyMhz carrier frequency in MHz
     * @param codeType optional signal code type (e.g., "C" for L1 C/A; "S", "L", or "X" for L1C)
     * @return carrier frequency label
     */
    public static String getQzssCf(double carrierFrequencyMhz, @Nullable String codeType) {
        if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1575.42, CF_TOLERANCE_MHZ)) {
            return isL1cCodeType(codeType) ? "L1C" : "L1";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1227.6, CF_TOLERANCE_MHZ)) {
            return "L2";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1176.45, CF_TOLERANCE_MHZ)) {
            return "L5";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1278.75, CF_TOLERANCE_MHZ)) {
            return "L6";
        } else {
            return CF_UNKNOWN;
        }
    }

    /**
     * Returns true if the provided RINEX 4.00 / {@code GnssStatus.getCodeType(int)} code type
     * corresponds to an L1C signal component ("S" for L1C Data, "L" for L1C Pilot, or "X" for L1C
     * Data+Pilot), false otherwise
     */
    private static boolean isL1cCodeType(@Nullable String codeType) {
        return "L".equals(codeType) || "S".equals(codeType) || "X".equals(codeType);
    }

    /**
     * Returns carrier frequency labels for the EU Galileo carrier frequencies
     * @param carrierFrequencyMhz carrier frequency in MHz
     * @return carrier frequency label
     */
    public static String getGalileoCf(double carrierFrequencyMhz) {
        if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1575.42, CF_TOLERANCE_MHZ)) {
            return "E1";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1191.795, CF_TOLERANCE_MHZ)) {
            return "E5";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1176.45, CF_TOLERANCE_MHZ)) {
            return "E5a";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1207.14, CF_TOLERANCE_MHZ)) {
            return "E5b";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1278.75, CF_TOLERANCE_MHZ)) {
            return "E6";
        } else {
            return CF_UNKNOWN;
        }
    }

    /**
     * Returns carrier frequency labels for the Indian IRNSS/NavIC carrier frequencies
     * @param carrierFrequencyMhz carrier frequency in MHz
     * @return carrier frequency label
     */
    public static String getIrnssCf(double carrierFrequencyMhz) {
        return getIrnssCf(carrierFrequencyMhz, null);
    }

    /**
     * Returns carrier frequency labels for the Indian IRNSS/NavIC carrier frequencies, using the
     * optional RINEX 4.00 / {@code GnssStatus.getCodeType(int)} {@code codeType} to identify
     * NavIC L1 signals ("D" for NavIC L1 Data, "P" for NavIC L1 Pilot) when a device GNSS HAL
     * hardcodes the legacy 1176.45 MHz (L5) frequency for all IRNSS entries (#889)
     *
     * @param carrierFrequencyMhz carrier frequency in MHz
     * @param codeType optional RINEX 4.00 signal code type
     * @return carrier frequency label
     */
    public static String getIrnssCf(double carrierFrequencyMhz, @Nullable String codeType) {
        if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1575.42, CF_TOLERANCE_MHZ)) {
            return "L1";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1176.45, CF_TOLERANCE_MHZ)) {
            return isIrnssL1OnlyCodeType(codeType) ? "L1" : "L5";
        } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 2492.028, CF_TOLERANCE_MHZ)) {
            return "S";
        } else {
            return CF_UNKNOWN;
        }
    }

    /**
     * Returns true if the provided RINEX 4.00 / {@code GnssStatus.getCodeType(int)} code type
     * exists exclusively on NavIC L1 ("D" for NavIC L1 Data or "P" for NavIC L1 Pilot, neither of
     * which exists on NavIC L5 or S-band), false otherwise
     */
    private static boolean isIrnssL1OnlyCodeType(@Nullable String codeType) {
        return "D".equals(codeType) || "P".equals(codeType);
    }

    /**
     * Returns carrier frequency labels for the SBAS carrier frequencies
     * @param svid the satellite ID
     * @param carrierFrequencyMhz carrier frequency in MHz
     * @return carrier frequency label
     */
    public static String getSbasCf(int svid, double carrierFrequencyMhz) {
        if (svid == 121 || svid == 123 || svid == 126 || svid == 136 || svid == 150) {
            // EGNOS - https://gssc.esa.int/navipedia/index.php/EGNOS_Space_Segment
            if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1575.42, CF_TOLERANCE_MHZ)) {
                return "L1";
            } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1176.45, CF_TOLERANCE_MHZ)) {
                return "L5";
            }
        } else if (svid == 122) {
            // SouthPAN (Australia/New Zealand)
            if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1575.42, CF_TOLERANCE_MHZ)) {
                return "L1";
            } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1176.45, CF_TOLERANCE_MHZ)) {
                return "L5";
            }
        } else if (svid == 129 || svid == 137 || svid == 139) {
            // MSAS (Japan) - https://gssc.esa.int/navipedia/index.php/MSAS_Space_Segment
            if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1575.42, CF_TOLERANCE_MHZ)) {
                return "L1";
            } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1176.45, CF_TOLERANCE_MHZ)) {
                return "L5";
            }
        } else if (svid == 127 || svid == 128 || svid == 132) {
            // GAGAN (India)
            if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1575.42, CF_TOLERANCE_MHZ)) {
                return "L1";
            }
        } else if (svid == 131 || svid == 133 || svid == 135 || svid == 138) {
            // WAAS (US)
            if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1575.42, CF_TOLERANCE_MHZ)) {
                return "L1";
            } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1176.45, CF_TOLERANCE_MHZ)) {
                return "L5";
            }
        } else if (svid == 125 || svid == 140 || svid == 141) {
            // SDCM (Russia) - broadcasts SBAS on L1 (1575.42 MHz) and L5 (1176.45 MHz) - #585
            if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1575.42, CF_TOLERANCE_MHZ)) {
                return "L1";
            } else if (MathUtils.fuzzyEquals(carrierFrequencyMhz, 1176.45, CF_TOLERANCE_MHZ)) {
                return "L5";
            }
        } else if (svid == 130 || svid == 143 || svid == 144) {
            // BDSBAS (China)
            return getBeidoucCf(carrierFrequencyMhz);
        }
        return CF_UNKNOWN;
    }

    /**
     * Returns the carrier frequency label (e.g. "L1") for the provided GNSS antenna's
     * carrier frequency. TODO - combine this with getCarrierFrequencyLabel(SatelliteStatus status)?
     * @param gnssAntennaInfo
     * @return the carrier frequency label (e.g. "L1") for the provided GNSS antenna's
     * carrier frequency
     */
    @RequiresApi(api = Build.VERSION_CODES.R)
    public static String getCarrierFrequencyLabel(GnssAntennaInfo gnssAntennaInfo) {
        String label;
        double cfMHz = gnssAntennaInfo.getCarrierFrequencyMHz();
        // Try each GNSS until we find a valid label
        label = getNavstarCF(cfMHz);
        if (label.equals(CF_UNKNOWN)) {
            label = getGalileoCf(cfMHz);
        }
        if (label.equals(CF_UNKNOWN)) {
            label = getGlonassCf(cfMHz);
        }
        if (label.equals(CF_UNKNOWN)) {
            label = getBeidoucCf(cfMHz);
        }
        if (label.equals(CF_UNKNOWN)) {
            label = getQzssCf(cfMHz);
        }
        if (label.equals(CF_UNKNOWN)) {
            label = getIrnssCf(cfMHz);
        }
        return label;
    }

    /**
     * Returns true if the provided carrier frequency label is a primary carrier frequency (e.g., "L1", "L1C")
     * (i.e., it is not a secondary frequency such as "L5") or false if it is not a primary carrier
     * frequency
     *
     * @param label carrier frequency label
     * @return true if the provided carrier frequency label is a primary carrier frequency (e.g., "L1", "L1C")
     * (i.e., it is not a secondary frequency such as "L5") or false if it is not a primary carrier
     * frequency
     */
    public static boolean isPrimaryCarrier(@Nullable String label) {
        return "L1".equals(label)
                || "L1C".equals(label)
                || "E1".equals(label)
                || "G1a".equals(label)
                || "B1I".equals(label)
                || "B1C".equals(label);
    }
}
