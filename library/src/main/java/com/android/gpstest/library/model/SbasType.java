/*
 * Copyright (C) 2013-2018 Sean J. Barbeau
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
package com.android.gpstest.library.model;

/**
 * Types of Satellite Based Augmentation Systems. See
 * https://gssc.esa.int/navipedia/index.php/SBAS_Systems and
 * http://mgex.igs.org/IGS_MGEX_Status_SBAS.php. Which PRN belongs to which system:
 * {@link com.android.gpstest.library.util.SatelliteUtil#toSbasType(int)}.
 */
public enum SbasType {
    WAAS, EGNOS, GAGAN, MSAS, SDCM,
    /** BDSBAS, the BeiDou SBAS */
    SNAS,
    SACCSA, SOUTHPAN,
    /** Korea Augmentation Satellite System */
    KASS,
    /** Pakistan's SBAS */
    PAK_SBAS,
    /** ASECNA's SBAS for Africa and the Indian Ocean */
    ANGA,
    /** Algeria's SBAS */
    A_SBAS,
    /** The UK's SBAS */
    UK_SBAS,
    UNKNOWN
}
