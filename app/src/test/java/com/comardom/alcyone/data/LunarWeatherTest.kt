package com.comardom.alcyone.data

import org.junit.Assert.*
import org.junit.Test

class LunarWeatherTest {
    @Test fun monthNamesAndDays() {
        assertEquals("闰六月", lunarLabel(20250725))
        assertEquals("十一月", lunarLabel(20251220))
        assertEquals("腊月", lunarLabel(20260119))
        assertEquals("廿一", lunarLabel(20260309))
        assertEquals("十三", lunarLabel(20260101))
    }

    @Test fun traditionalFestivalsAndTerms() {
        assertEquals("除夕", lunarLabel(20260216))
        assertEquals("春节", lunarLabel(20260217))
        assertEquals("端午节", lunarLabel(20260619))
        assertEquals("中秋节", lunarLabel(20260925))
        assertEquals("冬至", lunarLabel(20261222))
        assertEquals("立春", lunarLabel(20260204))
    }

    @Test fun elevenDayWindowCrossesYears() {
        val today = 20261230
        assertFalse(weatherInRange(today, 20261226))
        assertTrue(weatherInRange(today, 20261227))
        assertTrue(weatherInRange(today, 20270106))
        assertFalse(weatherInRange(today, 20270107))
    }

    @Test fun missingWeatherDoesNotShiftDays() {
        val forecast = parseForecast("""{"daily":{"time":["2026-12-21","2026-12-22"],
            "weather_code":[null,3],"temperature_2m_max":[8,8.2],"temperature_2m_min":[-3,-1.6]}}""")
        assertEquals(mapOf(20261222 to WeatherDay(3,8,-2)), forecast)
    }

    @Test fun savedLocationsKeepCoordinatesAndNames() {
        assertEquals(listOf(longting), weatherPlaces("""{"results":[${longting.json()},${longting.json()}]}"""))
    }
}
