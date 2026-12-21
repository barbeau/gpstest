/*
 * Copyright (C) 2026 The GPSTest contributors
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
package com.android.gpstest.library.osnma

/**
 * Feature toggles for Galileo OSNMA Receiver-Guidelines-compliant optimizations.
 *
 * [BASELINE] disables all optimizations to reproduce the pre-optimization engine behavior.
 */
internal data class OsnmaConfig(
    /** Verify MACSEQ from page 1 and FLX Tag-Info pages even when page 0 is missing */
    val mackFieldExtraction: Boolean = true,
    /** Search up to 16 missing bits of a TESLA key at subframe end (at most 2 chain steps) */
    val teslaKeySearch: Boolean = true,
    /** Infer missing DSM headers (page 1) from neighboring subframes and other satellites */
    val dsmHeaderInference: Boolean = true,
    /** Verify DSM-KROOT as soon as all bytes through the ECDSA signature have arrived */
    val krootPaddingSkip: Boolean = true,
    /** Expire unverified DSM buffers after 1 h (KROOT) / 13 h (PKR) per Receiver Guidelines */
    val dsmExpiry: Boolean = true,
    /** Recover missing CED words (WT 1-4) from Reed-Solomon parity words (WT 17-20) */
    val reedSolomonRecovery: Boolean = true
) {
    /** True when all optimization toggles are disabled to reproduce pre-optimization behavior */
    val isBaseline: Boolean get() = this == BASELINE

    companion object {
        val BASELINE = OsnmaConfig(
            mackFieldExtraction = false,
            teslaKeySearch = false,
            dsmHeaderInference = false,
            krootPaddingSkip = false,
            dsmExpiry = false,
            reedSolomonRecovery = false
        )
    }
}
