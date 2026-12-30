package com.angus.dylite.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CityLocationResolverTest {

    @Test
    fun findNearestCityMatchesMajorChineseCities() {
        assertEquals("北京", ChinaCityCatalog.findNearestCity(39.91, 116.40)?.name)
        assertEquals("上海", ChinaCityCatalog.findNearestCity(31.22, 121.48)?.name)
        assertEquals("深圳", ChinaCityCatalog.findNearestCity(22.55, 114.06)?.name)
        assertEquals("太原", ChinaCityCatalog.findNearestCity(37.87, 112.55)?.name)
        assertEquals("成都", ChinaCityCatalog.findNearestCity(30.57, 104.07)?.name)
        assertEquals("杭州", ChinaCityCatalog.findNearestCity(30.28, 120.16)?.name)
        assertEquals("海口", ChinaCityCatalog.findNearestCity(20.04, 110.20)?.name)
        assertEquals("乌鲁木齐", ChinaCityCatalog.findNearestCity(43.83, 87.62)?.name)
    }

    @Test
    fun findNearestCityRejectsOverseasCoordinates() {
        // New York & Tokyo should not be misattributed to a Chinese city
        assertNull(ChinaCityCatalog.findNearestCity(40.7128, -74.0060))
        assertNull(ChinaCityCatalog.findNearestCity(35.6762, 139.6503))
    }

    @Test
    fun parseAndValidateIpCityRejectsProvinceOnlyFallbacks() {
        assertNull(CityLocationResolver.parseAndValidateIpCity(city = "", pro = "山西省", rawCode = ""))
        assertNull(CityLocationResolver.parseAndValidateIpCity(city = "", pro = "广东省", rawCode = ""))
        assertNull(CityLocationResolver.parseAndValidateIpCity(city = "山西省", pro = "山西省", rawCode = ""))
        assertNull(CityLocationResolver.parseAndValidateIpCity(city = "", pro = "新疆维吾尔自治区", rawCode = ""))
    }

    @Test
    fun parseAndValidateIpCityAcceptsValidCitiesAndMunicipalities() {
        val sz = CityLocationResolver.parseAndValidateIpCity(city = "深圳市", pro = "广东省", rawCode = "")
        assertNotNull(sz)
        assertEquals("深圳", sz?.cityName)
        assertEquals("440300", sz?.cityCode)
        assertEquals(LocationSource.IP, sz?.source)

        val bj = CityLocationResolver.parseAndValidateIpCity(city = "", pro = "北京市", rawCode = "")
        assertNotNull(bj)
        assertEquals("北京", bj?.cityName)
        assertEquals("110000", bj?.cityCode)

        val hk = CityLocationResolver.parseAndValidateIpCity(city = "", pro = "香港特别行政区", rawCode = "")
        assertNotNull(hk)
        assertEquals("香港", hk?.cityName)
        assertEquals("810000", hk?.cityCode)
    }

    @Test
    fun catalogSearchAndLookupCompleteCityCodes() {
        val entry = ChinaCityCatalog.findByName("杭州市")
        assertNotNull(entry)
        assertEquals("330100", entry?.code)

        val results = ChinaCityCatalog.search("广东")
        assertTrue(results.any { it.name == "广州" })
        assertTrue(results.any { it.name == "深圳" })
    }
}
