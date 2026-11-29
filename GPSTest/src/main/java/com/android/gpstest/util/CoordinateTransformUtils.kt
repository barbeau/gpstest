/*
 * Copyright (C) 2026 GPSTest Contributors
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
package com.android.gpstest.util

import android.location.Location
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Bidirectional WGS-84 <-> GCJ-02 coordinate transformation utilities for Mainland China.
 * Uses a Mainland China polygon with explicit exclusions for Hong Kong, Macau, and Taiwan
 * so coordinates outside Mainland China are never shifted.
 */
object CoordinateTransformUtils {
    private const val A = 6378245.0
    private const val EE = 0.00669342162296594323

    // Mainland China outer polygon (lon, lat) in counter-clockwise order
    private val MAINLAND_POLYGON: Array<DoubleArray> = arrayOf(
        doubleArrayOf(73.50, 39.40),
        doubleArrayOf(74.80, 37.00),
        doubleArrayOf(78.00, 35.50),
        doubleArrayOf(79.10, 32.50),
        doubleArrayOf(81.50, 30.20),
        doubleArrayOf(85.00, 28.10),
        doubleArrayOf(88.80, 27.30),
        doubleArrayOf(92.00, 27.80),
        doubleArrayOf(97.30, 28.20),
        doubleArrayOf(97.80, 24.00),
        doubleArrayOf(99.50, 21.30),
        doubleArrayOf(102.20, 22.40),
        doubleArrayOf(105.50, 23.00),
        doubleArrayOf(108.05, 21.55),
        doubleArrayOf(110.50, 20.15),
        doubleArrayOf(113.55, 22.15),
        doubleArrayOf(114.40, 22.55),
        doubleArrayOf(117.20, 23.55),
        doubleArrayOf(119.65, 25.45),
        doubleArrayOf(121.00, 27.80),
        doubleArrayOf(122.40, 30.90),
        doubleArrayOf(121.95, 31.85),
        doubleArrayOf(120.30, 34.40),
        doubleArrayOf(122.75, 37.45),
        doubleArrayOf(120.10, 37.80),
        doubleArrayOf(119.20, 39.20),
        doubleArrayOf(121.20, 38.70),
        doubleArrayOf(124.35, 39.85),
        doubleArrayOf(126.90, 41.80),
        doubleArrayOf(130.65, 42.45),
        doubleArrayOf(131.20, 45.00),
        doubleArrayOf(134.80, 48.45),
        doubleArrayOf(130.00, 49.00),
        doubleArrayOf(126.00, 52.80),
        doubleArrayOf(122.00, 53.56),
        doubleArrayOf(119.50, 50.00),
        doubleArrayOf(115.50, 48.00),
        doubleArrayOf(119.90, 46.70),
        doubleArrayOf(116.00, 44.80),
        doubleArrayOf(111.50, 43.70),
        doubleArrayOf(105.00, 41.90),
        doubleArrayOf(96.50, 42.80),
        doubleArrayOf(90.50, 45.20),
        doubleArrayOf(87.80, 49.20),
        doubleArrayOf(85.50, 47.00),
        doubleArrayOf(82.50, 45.20),
        doubleArrayOf(80.20, 42.20),
        doubleArrayOf(75.50, 40.50)
    )

    // Hainan Island polygon (lon, lat)
    private val HAINAN_POLYGON: Array<DoubleArray> = arrayOf(
        doubleArrayOf(108.55, 18.40),
        doubleArrayOf(109.50, 18.10),
        doubleArrayOf(110.55, 18.70),
        doubleArrayOf(111.08, 19.65),
        doubleArrayOf(110.85, 20.18),
        doubleArrayOf(109.90, 20.12),
        doubleArrayOf(109.10, 19.60),
        doubleArrayOf(108.58, 19.10)
    )

    // Hong Kong exclusion polygon (lon, lat) - south of Shenzhen River
    private val HONG_KONG_POLYGON: Array<DoubleArray> = arrayOf(
        doubleArrayOf(113.82, 22.14),
        doubleArrayOf(114.45, 22.14),
        doubleArrayOf(114.45, 22.55),
        doubleArrayOf(114.23, 22.555),
        doubleArrayOf(114.12, 22.525),
        doubleArrayOf(114.00, 22.495),
        doubleArrayOf(113.88, 22.42),
        doubleArrayOf(113.82, 22.30)
    )

    // Macau exclusion polygon (lon, lat)
    private val MACAU_POLYGON: Array<DoubleArray> = arrayOf(
        doubleArrayOf(113.525, 22.105),
        doubleArrayOf(113.605, 22.105),
        doubleArrayOf(113.605, 22.217),
        doubleArrayOf(113.525, 22.217)
    )

    // Taiwan & offshore islands exclusion bounding box
    private fun isInTaiwanRegion(lat: Double, lon: Double): Boolean {
        if (lat in 21.80..25.40 && lon in 119.20..122.15) return true
        // Kinmen
        if (lat in 24.38..24.54 && lon in 118.20..118.50) return true
        // Matsu
        if (lat in 25.92..26.40 && lon in 119.90..120.55) return true
        return false
    }

    /**
     * Returns true if the coordinate falls inside Mainland China (excluding Hong Kong, Macau, and Taiwan).
     */
    @JvmStatic
    fun isInMainlandChina(lat: Double, lon: Double): Boolean {
        if (lon < 72.004 || lon > 137.8347 || lat < 18.0 || lat > 53.6) {
            return false
        }
        if (isInTaiwanRegion(lat, lon)) return false
        if (pointInPolygon(lon, lat, HONG_KONG_POLYGON)) return false
        if (pointInPolygon(lon, lat, MACAU_POLYGON)) return false
        return pointInPolygon(lon, lat, MAINLAND_POLYGON) || pointInPolygon(lon, lat, HAINAN_POLYGON)
    }

    private fun pointInPolygon(x: Double, y: Double, polygon: Array<DoubleArray>): Boolean {
        var inside = false
        var j = polygon.size - 1
        for (i in polygon.indices) {
            val xi = polygon[i][0]
            val yi = polygon[i][1]
            val xj = polygon[j][0]
            val yj = polygon[j][1]
            val intersect = ((yi > y) != (yj > y)) &&
                (x < (xj - xi) * (y - yi) / ((yj - yi) + 1e-15) + xi)
            if (intersect) inside = !inside
            j = i
        }
        return inside
    }

    /**
     * Converts WGS-84 (lat, lon) to GCJ-02 (lat, lon) if inside Mainland China; otherwise returns input unchanged.
     */
    @JvmStatic
    fun wgs84ToGcj02(wgsLat: Double, wgsLon: Double): Pair<Double, Double> {
        if (!isInMainlandChina(wgsLat, wgsLon)) {
            return Pair(wgsLat, wgsLon)
        }
        val (dLat, dLon) = delta(wgsLat, wgsLon)
        return Pair(wgsLat + dLat, wgsLon + dLon)
    }

    /**
     * High-precision iterative inverse conversion from GCJ-02 (lat, lon) back to WGS-84 (lat, lon)
     * if inside Mainland China; otherwise returns input unchanged.
     */
    @JvmStatic
    fun gcj02ToWgs84(gcjLat: Double, gcjLon: Double): Pair<Double, Double> {
        if (!isInMainlandChina(gcjLat, gcjLon)) {
            return Pair(gcjLat, gcjLon)
        }
        var wgsLat = gcjLat
        var wgsLon = gcjLon
        for (i in 0 until 15) {
            val (dLat, dLon) = delta(wgsLat, wgsLon)
            val estLat = wgsLat + dLat
            val estLon = wgsLon + dLon
            val errLat = estLat - gcjLat
            val errLon = estLon - gcjLon
            wgsLat -= errLat
            wgsLon -= errLon
            if (abs(errLat) < 1e-8 && abs(errLon) < 1e-8) {
                break
            }
        }
        return Pair(wgsLat, wgsLon)
    }

    /**
     * Returns a copy of [location] shifted from WGS-84 to GCJ-02 if inside Mainland China.
     */
    @JvmStatic
    fun wgs84ToGcj02Location(location: Location): Location {
        if (!isInMainlandChina(location.latitude, location.longitude)) {
            return location
        }
        val (gLat, gLon) = wgs84ToGcj02(location.latitude, location.longitude)
        return Location(location).apply {
            latitude = gLat
            longitude = gLon
        }
    }

    private fun delta(lat: Double, lon: Double): Pair<Double, Double> {
        var dLat = transformLat(lon - 105.0, lat - 35.0)
        var dLon = transformLon(lon - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1.0 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((A * (1.0 - EE)) / (magic * sqrtMagic) * PI)
        dLon = (dLon * 180.0) / (A / sqrtMagic * cos(radLat) * PI)
        return Pair(dLat, dLon)
    }

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLon(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }
}
