package com.music.bitchord.data.listentogether

import kotlin.math.abs
import kotlin.random.Random

/**
 * Curated global geographic & music datasets for Party Arcade mini-games:
 * - World countries with accurate centroids, continents & zoom tiers
 * - Refined equirectangular continent/island polygons for crisp vector rendering
 * - 42 famous worldwide landmarks with real internet photographs across cities, wonders & nature
 * - 30+ Atlas Blitz flag/capital rounds
 * - Dynamic + curated Song Blitz & Vibe Sync challenges
 */
object PartyArcadeData {

    val PLAYER_COLORS: List<Long> = listOf(
        0xFF38BDF8L, // Sky Cyan
        0xFFF43F5EL, // Rose Coral
        0xFFA855F7L, // Electric Violet
        0xFF10B981L, // Emerald Mint
        0xFFF59E0BL, // Solar Amber
        0xFFEC4899L, // Neon Pink
    )

    val WORLD_COUNTRIES: List<WorldCountry> = listOf(
        // North & Central America
        WorldCountry("Canada", "CA", "🇨🇦", 56.1, -106.3, tier = 1, continent = "North America"),
        WorldCountry("United States", "US", "🇺🇸", 39.8, -98.6, tier = 1, continent = "North America"),
        WorldCountry("Mexico", "MX", "🇲🇽", 23.6, -102.5, tier = 1, continent = "North America"),
        WorldCountry("Greenland", "GL", "🇬🇱", 71.7, -42.6, tier = 1, continent = "North America"),
        WorldCountry("Cuba", "CU", "🇨🇺", 21.5, -78.0, tier = 2, continent = "North America"),
        WorldCountry("Costa Rica", "CR", "🇨🇷", 9.9, -84.1, tier = 3, continent = "North America"),
        WorldCountry("Panama", "PA", "🇵🇦", 8.5, -80.8, tier = 3, continent = "North America"),
        // South America
        WorldCountry("Brazil", "BR", "🇧🇷", -14.2, -51.9, tier = 1, continent = "South America"),
        WorldCountry("Argentina", "AR", "🇦🇷", -38.4, -63.6, tier = 1, continent = "South America"),
        WorldCountry("Peru", "PE", "🇵🇪", -9.2, -75.0, tier = 2, continent = "South America"),
        WorldCountry("Colombia", "CO", "🇨🇴", 4.6, -74.3, tier = 2, continent = "South America"),
        WorldCountry("Chile", "CL", "🇨🇱", -35.7, -71.5, tier = 2, continent = "South America"),
        WorldCountry("Ecuador", "EC", "🇪🇨", -1.8, -78.2, tier = 3, continent = "South America"),
        WorldCountry("Bolivia", "BO", "🇧🇴", -16.3, -63.6, tier = 3, continent = "South America"),
        // Europe
        WorldCountry("United Kingdom", "GB", "🇬🇧", 54.0, -2.5, tier = 1, continent = "Europe"),
        WorldCountry("Ireland", "IE", "🇮🇪", 53.4, -8.2, tier = 3, continent = "Europe"),
        WorldCountry("France", "FR", "🇫🇷", 46.2, 2.2, tier = 1, continent = "Europe"),
        WorldCountry("Spain", "ES", "🇪🇸", 40.5, -3.7, tier = 1, continent = "Europe"),
        WorldCountry("Portugal", "PT", "🇵🇹", 39.4, -8.2, tier = 2, continent = "Europe"),
        WorldCountry("Germany", "DE", "🇩🇪", 51.2, 10.4, tier = 1, continent = "Europe"),
        WorldCountry("Italy", "IT", "🇮🇹", 42.5, 12.6, tier = 1, continent = "Europe"),
        WorldCountry("Switzerland", "CH", "🇨🇭", 46.8, 8.2, tier = 3, continent = "Europe"),
        WorldCountry("Netherlands", "NL", "🇳🇱", 52.1, 5.3, tier = 3, continent = "Europe"),
        WorldCountry("Belgium", "BE", "🇧🇪", 50.5, 4.5, tier = 3, continent = "Europe"),
        WorldCountry("Austria", "AT", "🇦🇹", 47.5, 14.5, tier = 3, continent = "Europe"),
        WorldCountry("Czechia", "CZ", "🇨🇿", 49.8, 15.5, tier = 3, continent = "Europe"),
        WorldCountry("Poland", "PL", "🇵🇱", 51.9, 19.1, tier = 2, continent = "Europe"),
        WorldCountry("Hungary", "HU", "🇭🇺", 47.2, 19.5, tier = 3, continent = "Europe"),
        WorldCountry("Croatia", "HR", "🇭🇷", 45.1, 15.2, tier = 3, continent = "Europe"),
        WorldCountry("Denmark", "DK", "🇩🇰", 56.2, 9.5, tier = 3, continent = "Europe"),
        WorldCountry("Norway", "NO", "🇳🇴", 60.5, 8.5, tier = 2, continent = "Europe"),
        WorldCountry("Sweden", "SE", "🇸🇪", 60.1, 18.6, tier = 2, continent = "Europe"),
        WorldCountry("Finland", "FI", "🇫🇮", 61.9, 25.7, tier = 2, continent = "Europe"),
        WorldCountry("Iceland", "IS", "🇮🇸", 64.9, -19.0, tier = 2, continent = "Europe"),
        WorldCountry("Greece", "GR", "🇬🇷", 39.1, 21.8, tier = 2, continent = "Europe"),
        WorldCountry("Ukraine", "UA", "🇺🇦", 48.4, 31.2, tier = 2, continent = "Europe"),
        WorldCountry("Romania", "RO", "🇷🇴", 45.9, 24.9, tier = 3, continent = "Europe"),
        // Africa
        WorldCountry("Morocco", "MA", "🇲🇦", 31.8, -7.1, tier = 2, continent = "Africa"),
        WorldCountry("Egypt", "EG", "🇪🇬", 26.8, 30.8, tier = 1, continent = "Africa"),
        WorldCountry("Algeria", "DZ", "🇩🇿", 28.0, 1.7, tier = 2, continent = "Africa"),
        WorldCountry("Nigeria", "NG", "🇳🇬", 9.1, 8.7, tier = 1, continent = "Africa"),
        WorldCountry("Kenya", "KE", "🇰🇪", -0.0, 37.9, tier = 2, continent = "Africa"),
        WorldCountry("Ethiopia", "ET", "🇪🇹", 9.1, 40.5, tier = 2, continent = "Africa"),
        WorldCountry("Tanzania", "TZ", "🇹🇿", -6.4, 34.9, tier = 2, continent = "Africa"),
        WorldCountry("Zambia", "ZM", "🇿🇲", -13.1, 27.8, tier = 3, continent = "Africa"),
        WorldCountry("Zimbabwe", "ZW", "🇿🇼", -19.0, 29.2, tier = 3, continent = "Africa"),
        WorldCountry("South Africa", "ZA", "🇿🇦", -30.6, 22.9, tier = 1, continent = "Africa"),
        WorldCountry("Madagascar", "MG", "🇲🇬", -18.8, 46.9, tier = 2, continent = "Africa"),
        // Middle East & Eurasia
        WorldCountry("Turkey", "TR", "🇹🇷", 39.0, 35.2, tier = 1, continent = "Middle East & Europe"),
        WorldCountry("Iran", "IR", "🇮🇷", 32.4, 53.7, tier = 1, continent = "Middle East"),
        WorldCountry("Saudi Arabia", "SA", "🇸🇦", 23.9, 45.1, tier = 1, continent = "Middle East"),
        WorldCountry("United Arab Emirates", "AE", "🇦🇪", 24.2, 54.4, tier = 2, continent = "Middle East"),
        WorldCountry("Jordan", "JO", "🇯🇴", 30.6, 36.2, tier = 3, continent = "Middle East"),
        WorldCountry("Iraq", "IQ", "🇮🇶", 33.2, 43.7, tier = 3, continent = "Middle East"),
        WorldCountry("Russia", "RU", "🇷🇺", 61.5, 95.0, tier = 1, continent = "Eurasia"),
        WorldCountry("Kazakhstan", "KZ", "🇰🇿", 48.0, 66.9, tier = 2, continent = "Asia"),
        // Asia
        WorldCountry("India", "IN", "🇮🇳", 20.6, 78.9, tier = 1, continent = "Asia"),
        WorldCountry("Pakistan", "PK", "🇵🇰", 30.4, 69.3, tier = 2, continent = "Asia"),
        WorldCountry("Nepal", "NP", "🇳🇵", 28.4, 84.1, tier = 3, continent = "Asia"),
        WorldCountry("Sri Lanka", "LK", "🇱🇰", 7.9, 80.7, tier = 3, continent = "Asia"),
        WorldCountry("China", "CN", "🇨🇳", 35.9, 104.2, tier = 1, continent = "Asia"),
        WorldCountry("Mongolia", "MN", "🇲🇳", 46.9, 103.8, tier = 2, continent = "Asia"),
        WorldCountry("Japan", "JP", "🇯🇵", 36.2, 138.3, tier = 1, continent = "Asia"),
        WorldCountry("South Korea", "KR", "🇰🇷", 35.9, 127.8, tier = 2, continent = "Asia"),
        WorldCountry("Taiwan", "TW", "🇹🇼", 23.7, 121.0, tier = 3, continent = "Asia"),
        WorldCountry("Thailand", "TH", "🇹🇭", 15.9, 101.0, tier = 2, continent = "Asia"),
        WorldCountry("Vietnam", "VN", "🇻🇳", 14.1, 108.3, tier = 2, continent = "Asia"),
        WorldCountry("Cambodia", "KH", "🇰🇭", 12.6, 104.9, tier = 3, continent = "Asia"),
        WorldCountry("Malaysia", "MY", "🇲🇾", 4.2, 102.0, tier = 3, continent = "Asia"),
        WorldCountry("Singapore", "SG", "🇸🇬", 1.35, 103.8, tier = 3, continent = "Asia"),
        WorldCountry("Indonesia", "ID", "🇮🇩", -2.5, 118.0, tier = 1, continent = "Asia"),
        WorldCountry("Philippines", "PH", "🇵🇭", 12.9, 121.8, tier = 2, continent = "Asia"),
        // Oceania
        WorldCountry("Australia", "AU", "🇦🇺", -25.3, 133.8, tier = 1, continent = "Oceania"),
        WorldCountry("New Zealand", "NZ", "🇳🇿", -41.3, 174.8, tier = 1, continent = "Oceania"),
    )

    fun nearestCountry(lat: Double, lon: Double): WorldCountry {
        return WORLD_COUNTRIES.minBy { GeoMath.distanceKm(lat, lon, it.lat, it.lon) }
    }

    fun searchCountries(query: String, limit: Int = 8): List<WorldCountry> {
        val clean = query.trim().lowercase()
        if (clean.isEmpty()) {
            return WORLD_COUNTRIES.filter { it.tier == 1 }.take(limit)
        }
        val prefix = WORLD_COUNTRIES.filter {
            it.name.lowercase().startsWith(clean) || it.code.equals(clean, ignoreCase = true)
        }
        val contains = WORLD_COUNTRIES.filter {
            it !in prefix && (
                it.name.lowercase().contains(clean) ||
                    it.continent.lowercase().contains(clean)
                )
        }
        return (prefix + contains).take(limit)
    }

    data class MapRegionPreset(
        val id: String,
        val label: String,
        val centerLat: Double,
        val centerLon: Double,
        val zoom: Float,
    )

    val MAP_REGION_PRESETS: List<MapRegionPreset> = listOf(
        MapRegionPreset("world", "World", 18.0, 8.0, 1.0f),
        MapRegionPreset("americas", "Americas", 16.0, -82.0, 1.85f),
        MapRegionPreset("europe", "Europe", 49.0, 11.0, 3.2f),
        MapRegionPreset("africa_me", "Africa & ME", 10.0, 26.0, 2.15f),
        MapRegionPreset("asia", "Asia", 31.0, 102.0, 2.1f),
        MapRegionPreset("oceania", "Oceania", -28.0, 146.0, 2.75f),
    )

    /**
     * Refined vector continent & major island polygons as (lon, lat) pairs in degrees
     * for crisp equirectangular coastlines across all zoom levels.
     */
    val WORLD_MAP_CONTINENTS: List<List<Pair<Float, Float>>> = listOf(
        // North & Central America (with Hudson Bay, Baja, Florida, Yucatan, Alaska)
        listOf(
            -168f to 66f, -162f to 71f, -142f to 70f, -124f to 71f, -102f to 70f,
            -95f to 74f, -84f to 71f, -80f to 64f, -92f to 61f, -88f to 55f,
            -79f to 53f, -77f to 62f, -64f to 62f, -55f to 52f, -61f to 46f,
            -67f to 45f, -70f to 42f, -75f to 36f, -81f to 31f, -80f to 25f,
            -83f to 29f, -89f to 30f, -97f to 26f, -96f to 19f, -90f to 21f,
            -87f to 21f, -88f to 16f, -83f to 15f, -83f to 9f, -78f to 8f,
            -82f to 8f, -87f to 13f, -93f to 15f, -105f to 19f, -106f to 24f,
            -110f to 23f, -114f to 29f, -117f to 32f, -122f to 37f, -124f to 42f,
            -124f to 49f, -133f to 55f, -140f to 59f, -151f to 60f, -161f to 56f,
            -166f to 60f,
        ),
        // Greenland
        listOf(
            -51f to 60f, -43f to 60f, -33f to 68f, -21f to 71f, -18f to 81f,
            -38f to 83f, -58f to 82f, -70f to 77f, -56f to 68f,
        ),
        // Cuba, Hispaniola & Caribbean islands
        listOf(-85f to 22f, -74f to 20f, -76f to 22f, -83f to 23f),
        listOf(-74f to 19f, -68f to 18.5f, -69f to 20f, -73f to 20f),
        // South America
        listOf(
            -78f to 9f, -74f to 11f, -71f to 12f, -62f to 10f, -51f to 2f,
            -49f to -1f, -35f to -6f, -38f to -13f, -41f to -22f, -48f to -27f,
            -53f to -34f, -58f to -38f, -64f to -41f, -66f to -48f, -68f to -54f,
            -74f to -52f, -75f to -44f, -72f to -34f, -70f to -20f, -77f to -12f,
            -81f to -5f, -79f to 2f,
        ),
        // Great Britain & Ireland & Iceland
        listOf(
            -5.5f to 50.1f, 1.4f to 51.1f, 1.7f to 52.8f, -0.5f to 54.4f,
            -2.1f to 57.7f, -5.8f to 58.4f, -6.1f to 55.2f, -3.5f to 53.3f,
            -5.2f to 51.8f,
        ),
        listOf(-10.2f to 51.8f, -6.1f to 52.1f, -5.8f to 55.1f, -9.8f to 54.6f),
        listOf(-24f to 64f, -14f to 64.5f, -15f to 66.5f, -23f to 66f),
        // Mainland Europe & Asia (Eurasia — detailed Iberian, Italian, Balkan, Arabian, Indian & SE Asia coasts)
        listOf(
            -9.3f to 37.1f, -9.2f to 43.3f, -1.8f to 43.4f, -4.8f to 48.4f, 1.9f to 50.9f,
            6.5f to 53.5f, 8.5f to 54.8f, 10.6f to 57.7f, 11.2f to 55.5f, 6.2f to 58.8f,
            5.0f to 61.5f, 12.0f to 67.2f, 20.0f to 70.2f, 28.5f to 71.1f, 41.0f to 67.5f,
            44.0f to 66.0f, 68.0f to 70.0f, 104.0f to 77.2f, 140.0f to 73.0f, 178.0f to 66.2f,
            170.0f to 60.2f, 162.0f to 59.5f, 156.5f to 51.0f, 161.0f to 56.0f, 142.0f to 54.0f,
            136.0f to 45.0f, 129.2f to 35.1f, 126.2f to 35.1f, 126.5f to 39.2f, 121.8f to 39.0f,
            118.0f to 38.5f, 122.0f to 37.0f, 121.5f to 31.2f, 120.5f to 26.0f, 114.2f to 22.3f,
            108.5f to 21.0f, 109.2f to 12.2f, 105.0f to 8.6f, 100.5f to 13.5f, 103.8f to 1.4f,
            99.8f to 7.8f, 98.2f to 15.8f, 94.5f to 16.0f, 91.8f to 21.8f, 88.2f to 21.6f,
            80.3f to 13.1f, 77.5f to 8.1f, 73.0f to 19.0f, 68.8f to 23.0f, 66.8f to 25.0f,
            57.0f to 25.5f, 54.0f to 24.4f, 50.5f to 26.2f, 48.0f to 30.0f, 56.2f to 27.1f,
            59.8f to 22.5f, 53.0f to 16.5f, 43.5f to 12.6f, 39.0f to 21.5f, 34.8f to 29.5f,
            35.5f to 36.5f, 27.0f to 37.0f, 26.2f to 40.2f, 23.8f to 37.9f, 22.5f to 36.4f,
            19.6f to 40.4f, 16.2f to 41.9f, 18.4f to 40.1f, 15.6f to 38.1f, 13.8f to 40.8f,
            12.3f to 44.4f, 9.0f to 44.4f, 5.4f to 43.3f, 3.1f to 42.4f, -0.4f to 39.4f,
            -5.5f to 36.0f,
        ),
        // Sicily & Sardinia & Crete
        listOf(12.5f to 38.0f, 15.6f to 38.2f, 15.1f to 36.7f, 12.6f to 37.6f),
        listOf(8.2f to 39.0f, 9.7f to 39.2f, 9.5f to 41.1f, 8.3f to 40.9f),
        // Sri Lanka & Taiwan
        listOf(79.8f to 9.6f, 81.8f to 7.4f, 80.5f to 6.0f, 79.7f to 7.8f),
        listOf(120.1f to 23.0f, 121.6f to 25.1f, 121.8f to 22.8f, 120.7f to 21.9f),
        // Africa
        listOf(
            -5.9f to 35.8f, 3.0f to 36.8f, 10.5f to 37.2f, 11.2f to 33.0f, 15.0f to 32.3f,
            20.1f to 32.1f, 32.3f to 31.3f, 39.2f to 20.5f, 43.3f to 12.6f, 51.3f to 11.9f,
            45.3f to 2.0f, 40.5f to -2.5f, 40.6f to -14.8f, 35.4f to -19.8f, 32.8f to -26.0f,
            28.0f to -33.0f, 20.0f to -34.8f, 18.3f to -34.1f, 14.5f to -22.9f, 12.0f to -15.0f,
            12.3f to -6.0f, 9.4f to 3.9f, 3.4f to 6.4f, -7.8f to 4.5f, -17.5f to 14.7f,
            -16.0f to 21.0f, -13.2f to 27.2f, -9.6f to 30.4f,
        ),
        // Madagascar
        listOf(44.2f to -25.1f, 47.2f to -25.0f, 50.4f to -15.3f, 49.3f to -12.0f, 44.3f to -18.8f),
        // Japan (Honshu, Hokkaido, Kyushu)
        listOf(130.2f to 31.4f, 136.5f to 34.4f, 140.9f to 36.0f, 141.5f to 41.2f, 139.8f to 40.2f, 136.8f to 37.0f, 130.8f to 33.9f),
        listOf(140.1f to 41.5f, 145.6f to 43.3f, 143.0f to 45.4f, 140.0f to 43.8f),
        // Sumatra & Java / Borneo / Sulawesi / Philippines
        listOf(95.3f to 5.5f, 105.8f to -5.9f, 114.4f to -8.4f, 112.8f to -7.0f, 104.5f to -2.0f, 97.9f to 3.5f),
        listOf(109.1f to -2.8f, 117.8f to -3.5f, 118.6f to 5.6f, 115.2f to 6.9f, 109.8f to 1.8f),
        listOf(120.2f to 13.8f, 126.2f to 7.0f, 122.4f to 18.4f, 119.8f to 16.0f),
        // Australia
        listOf(
            113.6f to -22.2f, 122.2f to -17.9f, 130.8f to -12.4f, 136.8f to -12.3f, 136.0f to -15.5f,
            140.8f to -17.6f, 142.5f to -10.7f, 146.3f to -18.2f, 153.5f to -28.2f, 150.0f to -37.5f,
            144.8f to -38.4f, 138.5f to -35.1f, 131.0f to -31.8f, 122.0f to -33.9f, 115.1f to -34.3f,
            113.2f to -26.2f,
        ),
        // New Zealand (North & South Islands)
        listOf(172.7f to -34.5f, 178.5f to -37.7f, 175.2f to -41.5f, 174.1f to -39.1f),
        listOf(166.5f to -46.1f, 170.5f to -45.9f, 174.0f to -41.7f, 171.2f to -42.5f),
    )

    val WORLD_LANDMARKS: List<WorldLandmark> = listOf(
        // --- SKYLINES & MODERN ICONS (14) ---
        WorldLandmark(
            id = "eiffel",
            name = "Eiffel Tower",
            city = "Paris",
            country = "France",
            flag = "🇫🇷",
            lat = 48.8584,
            lon = 2.2945,
            clueText = "Built for the 1889 World's Fair along the Seine River in Western Europe.",
            silhouette = LandmarkSilhouette.TOWER,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Tour_Eiffel_Wikimedia_Commons.jpg?width=900",
            pack = WorldLandmarkPack.SKYLINES,
        ),
        WorldLandmark(
            id = "statue_liberty",
            name = "Statue of Liberty",
            city = "New York",
            country = "United States",
            flag = "🇺🇸",
            lat = 40.6892,
            lon = -74.0445,
            clueText = "Copper neoclassical sculpture welcoming ships into a famous Atlantic harbor.",
            silhouette = LandmarkSilhouette.STATUE,
            imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/d/dd/Lady_Liberty_under_a_blue_sky_%28cropped%29.jpg/800px-Lady_Liberty_under_a_blue_sky_%28cropped%29.jpg",
            pack = WorldLandmarkPack.SKYLINES,
        ),
        WorldLandmark(
            id = "burj_khalifa",
            name = "Burj Khalifa",
            city = "Dubai",
            country = "United Arab Emirates",
            flag = "🇦🇪",
            lat = 25.1972,
            lon = 55.2744,
            clueText = "World's tallest glass spire rising over the Persian Gulf coast.",
            silhouette = LandmarkSilhouette.SKYSCRAPER,
            imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/9/93/Burj_Khalifa_building.jpg/640px-Burj_Khalifa_building.jpg",
            pack = WorldLandmarkPack.SKYLINES,
        ),
        WorldLandmark(
            id = "big_ben",
            name = "Elizabeth Tower (Big Ben)",
            city = "London",
            country = "United Kingdom",
            flag = "🇬🇧",
            lat = 51.5007,
            lon = -0.1246,
            clueText = "Neo-Gothic clock tower chiming along the River Thames.",
            silhouette = LandmarkSilhouette.CLOCK_TOWER,
            imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/9/93/Clock_Tower_-_Palace_of_Westminster%2C_London_-_May_2007.jpg/640px-Clock_Tower_-_Palace_of_Westminster%2C_London_-_May_2007.jpg",
            pack = WorldLandmarkPack.SKYLINES,
        ),
        WorldLandmark(
            id = "sagrada_familia",
            name = "Basílica de la Sagrada Família",
            city = "Barcelona",
            country = "Spain",
            flag = "🇪🇸",
            lat = 41.4036,
            lon = 2.1744,
            clueText = "Gaudí's soaring modernist spires along the Iberian Mediterranean coast.",
            silhouette = LandmarkSilhouette.CATHEDRAL,
            imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/2/26/%CE%A3%CE%B1%CE%B3%CF%81%CE%AC%CE%B4%CE%B1_%CE%A6%CE%B1%CE%BC%CE%AF%CE%BB%CE%B9%CE%B1_2941.jpg/640px-%CE%A3%CE%B1%CE%B3%CF%81%CE%AC%CE%B4%CE%B1_%CE%A6%CE%B1%CE%BC%CE%AF%CE%BB%CE%B9%CE%B1_2941.jpg",
            pack = WorldLandmarkPack.SKYLINES,
        ),
        WorldLandmark(
            id = "tower_bridge",
            name = "Tower Bridge",
            city = "London",
            country = "United Kingdom",
            flag = "🇬🇧",
            lat = 51.5055,
            lon = -0.0754,
            clueText = "Twin Victorian Gothic bridge towers spanning a misty British river.",
            silhouette = LandmarkSilhouette.BRIDGE,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Tower_Bridge_4K.jpg?width=900",
            pack = WorldLandmarkPack.SKYLINES,
        ),
        WorldLandmark(
            id = "pisa",
            name = "Leaning Tower of Pisa",
            city = "Pisa",
            country = "Italy",
            flag = "🇮🇹",
            lat = 43.7230,
            lon = 10.3966,
            clueText = "Tilted white marble bell tower on the Field of Miracles in Tuscany.",
            silhouette = LandmarkSilhouette.TOWER,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/The_Leaning_Tower_of_Pisa_SB.jpeg?width=900",
            pack = WorldLandmarkPack.SKYLINES,
        ),
        WorldLandmark(
            id = "brandenburg_gate",
            name = "Brandenburg Gate",
            city = "Berlin",
            country = "Germany",
            flag = "🇩🇪",
            lat = 52.5163,
            lon = 13.3777,
            clueText = "18th-century neoclassical monument crowned by a bronze quadriga in Central Europe.",
            silhouette = LandmarkSilhouette.AMPHITHEATER,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Brandenburger_Tor_abends.jpg?width=900",
            pack = WorldLandmarkPack.SKYLINES,
        ),
        WorldLandmark(
            id = "neuschwanstein",
            name = "Neuschwanstein Castle",
            city = "Schwangau",
            country = "Germany",
            flag = "🇩🇪",
            lat = 47.5576,
            lon = 10.7498,
            clueText = "Fairytale 19th-century Romanesque Revival palace perched above Bavarian forests.",
            silhouette = LandmarkSilhouette.CATHEDRAL,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Castle_Neuschwanstein.jpg?width=900",
            pack = WorldLandmarkPack.SKYLINES,
        ),
        WorldLandmark(
            id = "cn_tower",
            name = "CN Tower",
            city = "Toronto",
            country = "Canada",
            flag = "🇨🇦",
            lat = 43.6426,
            lon = -79.3871,
            clueText = "553-meter needle observation tower overlooking Lake Ontario.",
            silhouette = LandmarkSilhouette.SKYSCRAPER,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/CN_Tower%2C_Toronto%2C_Canada_%2821840019935%29.jpg?width=900",
            pack = WorldLandmarkPack.SKYLINES,
        ),
        WorldLandmark(
            id = "marina_bay_sands",
            name = "Marina Bay Sands",
            city = "Singapore",
            country = "Singapore",
            flag = "🇸🇬",
            lat = 1.2834,
            lon = 103.8607,
            clueText = "Three curved hotel towers joined by a ship-shaped SkyPark at the tip of the Malay Peninsula.",
            silhouette = LandmarkSilhouette.SKYSCRAPER,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Marina_Bay_Sands%2C_Singapore_1.jpg?width=900",
            pack = WorldLandmarkPack.SKYLINES,
        ),
        WorldLandmark(
            id = "saint_basils",
            name = "Saint Basil's Cathedral",
            city = "Moscow",
            country = "Russia",
            flag = "🇷🇺",
            lat = 55.7525,
            lon = 37.6231,
            clueText = "Vibrant swirling onion domes anchoring Red Square along the Moskva River.",
            silhouette = LandmarkSilhouette.CATHEDRAL,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Saint_Basil%27s_Cathedral_and_the_Red_Square.jpg?width=900",
            pack = WorldLandmarkPack.SKYLINES,
        ),
        WorldLandmark(
            id = "charles_bridge",
            name = "Charles Bridge",
            city = "Prague",
            country = "Czechia",
            flag = "🇨🇿",
            lat = 50.0865,
            lon = 14.4114,
            clueText = "14th-century stone Gothic bridge lined with statues over the Vltava River.",
            silhouette = LandmarkSilhouette.BRIDGE,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Charles_Bridge_%28Prague%29.jpg?width=900",
            pack = WorldLandmarkPack.SKYLINES,
        ),
        WorldLandmark(
            id = "sheikh_zayed_mosque",
            name = "Sheikh Zayed Grand Mosque",
            city = "Abu Dhabi",
            country = "United Arab Emirates",
            flag = "🇦🇪",
            lat = 24.4128,
            lon = 54.4750,
            clueText = "82 white marble domes and reflecting pools on an Arabian Gulf island capital.",
            silhouette = LandmarkSilhouette.DOME_PALACE,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Sheikh_Zayed_Grand_Mosque%2C_the_entrance_to_the_parking_area..JPG?width=900",
            pack = WorldLandmarkPack.SKYLINES,
        ),

        // --- ANCIENT & WORLD WONDERS (14) ---
        WorldLandmark(
            id = "colosseum",
            name = "The Colosseum",
            city = "Rome",
            country = "Italy",
            flag = "🇮🇹",
            lat = 41.8902,
            lon = 12.4922,
            clueText = "An iconic Flavian travertine amphitheater in the Mediterranean heartland.",
            silhouette = LandmarkSilhouette.AMPHITHEATER,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Colosseum.jpg?width=900",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "taj_mahal",
            name = "Taj Mahal",
            city = "Agra",
            country = "India",
            flag = "🇮🇳",
            lat = 27.1751,
            lon = 78.0421,
            clueText = "A 17th-century ivory-white marble mausoleum on the Yamuna River.",
            silhouette = LandmarkSilhouette.DOME_PALACE,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Taj_Mahal.jpg?width=900",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "giza",
            name = "Pyramids of Giza & Sphinx",
            city = "Giza",
            country = "Egypt",
            flag = "🇪🇬",
            lat = 29.9792,
            lon = 31.1342,
            clueText = "Limestone tombs guarding the Nile Delta in North Africa.",
            silhouette = LandmarkSilhouette.PYRAMIDS,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/All_Gizah_Pyramids.jpg?width=900",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "machu_picchu",
            name = "Machu Picchu",
            city = "Cusco Region",
            country = "Peru",
            flag = "🇵🇪",
            lat = -13.1631,
            lon = -72.5450,
            clueText = "15th-century terraced stone citadel perched high in the Andes Mountains.",
            silhouette = LandmarkSilhouette.MOUNTAIN_RUINS,
            imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/e/eb/Machu_Picchu%2C_Peru.jpg/800px-Machu_Picchu%2C_Peru.jpg",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "petra",
            name = "Al-Khazneh (Petra)",
            city = "Ma'an",
            country = "Jordan",
            flag = "🇯🇴",
            lat = 30.3285,
            lon = 35.4444,
            clueText = "Rose-red sandstone facade carved directly into a desert canyon cliff.",
            silhouette = LandmarkSilhouette.CANYON_TEMPLE,
            imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/2/2f/Treasury_petra_crop.jpeg/640px-Treasury_petra_crop.jpeg",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "angkor_wat",
            name = "Angkor Wat",
            city = "Siem Reap",
            country = "Cambodia",
            flag = "🇰🇭",
            lat = 13.4125,
            lon = 103.8670,
            clueText = "Lotus-bud stone towers surrounded by a grand Southeast Asian moat.",
            silhouette = LandmarkSilhouette.TEMPLE_SPIRES,
            imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/4/41/Angkor_Wat.jpg/800px-Angkor_Wat.jpg",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "great_wall",
            name = "Great Wall of China",
            city = "Jinshanling / Beijing",
            country = "China",
            flag = "🇨🇳",
            lat = 40.6769,
            lon = 117.2319,
            clueText = "Ancient stone fortifications snaking across misty northern mountain ridges.",
            silhouette = LandmarkSilhouette.MOUNTAIN_RUINS,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/The_Great_Wall_of_China_at_Jinshanling-edit.jpg?width=900",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "parthenon",
            name = "The Parthenon (Acropolis)",
            city = "Athens",
            country = "Greece",
            flag = "🇬🇷",
            lat = 37.9715,
            lon = 23.7267,
            clueText = "Classical Doric marble temple crowning a limestone citadel above the Aegean.",
            silhouette = LandmarkSilhouette.AMPHITHEATER,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/The_Parthenon_in_Athens.jpg?width=900",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "chichen_itza",
            name = "El Castillo (Chichen Itza)",
            city = "Yucatán",
            country = "Mexico",
            flag = "🇲🇽",
            lat = 20.6843,
            lon = -88.5678,
            clueText = "Stepped Maya temple pyramid deep inside a tropical Central American peninsula.",
            silhouette = LandmarkSilhouette.PYRAMIDS,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Chichen_Itza_3.jpg?width=900",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "hagia_sophia",
            name = "Hagia Sophia",
            city = "Istanbul",
            country = "Turkey",
            flag = "🇹🇷",
            lat = 41.0086,
            lon = 28.9802,
            clueText = "Massive 6th-century domed landmark straddling the Bosphorus Strait.",
            silhouette = LandmarkSilhouette.DOME_PALACE,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Hagia_Sophia_Mars_2013.jpg?width=900",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "alhambra",
            name = "The Alhambra",
            city = "Granada",
            country = "Spain",
            flag = "🇪🇸",
            lat = 37.1761,
            lon = -3.5881,
            clueText = "Terracotta Moorish palace fortress backed by the Sierra Nevada peaks.",
            silhouette = LandmarkSilhouette.DOME_PALACE,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Alhambra-Granada.jpg?width=900",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "moai_rapa_nui",
            name = "Moai Statues (Rano Raraku)",
            city = "Easter Island",
            country = "Chile",
            flag = "🇨🇱",
            lat = -27.1259,
            lon = -109.2886,
            clueText = "Monolithic volcanic tuff figures carved on one of Earth's most remote Pacific islands.",
            silhouette = LandmarkSilhouette.STATUE,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Moai_Rano_raraku.jpg?width=900",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "fushimi_inari",
            name = "Fushimi Inari Taisha",
            city = "Kyoto",
            country = "Japan",
            flag = "🇯🇵",
            lat = 34.9671,
            lon = 135.7727,
            clueText = "Thousands of vermilion torii gates winding through a sacred forested mountain.",
            silhouette = LandmarkSilhouette.TEMPLE_SPIRES,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Torii_path_with_lantern_at_Fushimi_Inari_Taisha_Shrine%2C_Kyoto%2C_Japan.jpg?width=900",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "stonehenge",
            name = "Stonehenge",
            city = "Wiltshire",
            country = "United Kingdom",
            flag = "🇬🇧",
            lat = 51.1789,
            lon = -1.8262,
            clueText = "Prehistoric sarsen megalith circle standing on Salisbury Plain.",
            silhouette = LandmarkSilhouette.AMPHITHEATER,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Stonehenge_Total.jpg?width=900",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "gyeongbokgung",
            name = "Gyeongbokgung Palace",
            city = "Seoul",
            country = "South Korea",
            flag = "🇰🇷",
            lat = 37.5796,
            lon = 126.9770,
            clueText = "14th-century Joseon royal courtyard framed by rocky northern granite peaks.",
            silhouette = LandmarkSilhouette.TEMPLE_SPIRES,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Korea_gyeongbokgung.jpg?width=900",
            pack = WorldLandmarkPack.WONDERS,
        ),
        WorldLandmark(
            id = "forbidden_city",
            name = "The Forbidden City",
            city = "Beijing",
            country = "China",
            flag = "🇨🇳",
            lat = 39.9163,
            lon = 116.3972,
            clueText = "Imperial Ming & Qing golden-tiled palace complex at the center of China's capital.",
            silhouette = LandmarkSilhouette.TEMPLE_SPIRES,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Forbidden_City_Panorama_1.jpg?width=900",
            pack = WorldLandmarkPack.WONDERS,
        ),

        // --- PEAKS, COASTS & NATURAL WONDERS (12) ---
        WorldLandmark(
            id = "fuji",
            name = "Mount Fuji",
            city = "Fujiyoshida",
            country = "Japan",
            flag = "🇯🇵",
            lat = 35.3606,
            lon = 138.7274,
            clueText = "A snow-crowned stratovolcano overlooking an East Asian island nation.",
            silhouette = LandmarkSilhouette.MOUNTAIN_PAGODA,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Mt._Fuji.jpg?width=900",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "sydney_opera",
            name = "Sydney Opera House",
            city = "Sydney",
            country = "Australia",
            flag = "🇦🇺",
            lat = -33.8568,
            lon = 151.2153,
            clueText = "Interlocking white shell roofs beside a Southern Hemisphere harbor.",
            silhouette = LandmarkSilhouette.OPERA_SAILS,
            imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a0/Sydney_Australia._%2821339175489%29.jpg/800px-Sydney_Australia._%2821339175489%29.jpg",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "christ_redeemer",
            name = "Christ the Redeemer",
            city = "Rio de Janeiro",
            country = "Brazil",
            flag = "🇧🇷",
            lat = -22.9519,
            lon = -43.2105,
            clueText = "Art Deco statue atop Mount Corcovado overlooking Sugarloaf Bay.",
            silhouette = LandmarkSilhouette.STATUE,
            imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/4/4f/Christ_the_Redeemer_-_Cristo_Redentor.jpg/800px-Christ_the_Redeemer_-_Cristo_Redentor.jpg",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "golden_gate",
            name = "Golden Gate Bridge",
            city = "San Francisco",
            country = "United States",
            flag = "🇺🇸",
            lat = 37.8199,
            lon = -122.4783,
            clueText = "International Orange suspension towers spanning a foggy Pacific strait.",
            silhouette = LandmarkSilhouette.BRIDGE,
            imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/0/0c/GoldenGateBridge-001.jpg/800px-GoldenGateBridge-001.jpg",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "santorini",
            name = "Oia Blue Domes",
            city = "Santorini",
            country = "Greece",
            flag = "🇬🇷",
            lat = 36.4618,
            lon = 25.3753,
            clueText = "Whitewashed caldera cliff village overlooking the Aegean Sea.",
            silhouette = LandmarkSilhouette.ISLAND_DOMES,
            imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/6/6d/Oia%2C_Santorini_HDR_sunset.jpg/800px-Oia%2C_Santorini_HDR_sunset.jpg",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "victoria_falls",
            name = "Victoria Falls",
            city = "Livingstone / Victoria Falls",
            country = "Zambia & Zimbabwe",
            flag = "🇿🇲",
            lat = -17.9243,
            lon = 25.8572,
            clueText = "Mosi-oa-Tunya — 'The Smoke That Thunders' — plunging into the Zambezi Gorge.",
            silhouette = LandmarkSilhouette.CANYON_TEMPLE,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Cataratas_Victoria%2C_Zambia-Zimbabue%2C_2018-07-27%2C_DD_04.jpg?width=900",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "table_mountain",
            name = "Table Mountain",
            city = "Cape Town",
            country = "South Africa",
            flag = "🇿🇦",
            lat = -33.9628,
            lon = 18.4098,
            clueText = "Flat-topped sandstone plateau overlooking the Cape Peninsula where two oceans meet.",
            silhouette = LandmarkSilhouette.MOUNTAIN_RUINS,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Table_Mountain_DanieVDM.jpg?width=900",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "kilimanjaro",
            name = "Mount Kilimanjaro",
            city = "Kilimanjaro Region",
            country = "Tanzania",
            flag = "🇹🇿",
            lat = -3.0674,
            lon = 37.3556,
            clueText = "Africa's highest dormant volcano rising solitary with glaciers above savanna plains.",
            silhouette = LandmarkSilhouette.MOUNTAIN_PAGODA,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Mount_Kilimanjaro.jpg?width=900",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "lake_louise",
            name = "Lake Louise (Banff)",
            city = "Alberta Rockies",
            country = "Canada",
            flag = "🇨🇦",
            lat = 51.4167,
            lon = -116.2167,
            clueText = "Turquoise glacial-fed alpine lake framed by Victoria Glacier.",
            silhouette = LandmarkSilhouette.MOUNTAIN_PAGODA,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Lake_Louise_and_the_Victoria_Glacier.jpg?width=900",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "grand_canyon",
            name = "Grand Canyon",
            city = "Arizona",
            country = "United States",
            flag = "🇺🇸",
            lat = 36.1069,
            lon = -112.1129,
            clueText = "Layered red rock cliffs carved over millions of years by the Colorado River.",
            silhouette = LandmarkSilhouette.CANYON_TEMPLE,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Grand_Canyon_National_Park-Arizona1511.JPG?width=900",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "milford_sound",
            name = "Milford Sound (Mitre Peak)",
            city = "Fiordland",
            country = "New Zealand",
            flag = "🇳🇿",
            lat = -44.6414,
            lon = 167.8974,
            clueText = "Steep dark-granite fjord walls and cascading waterfalls on the South Island coast.",
            silhouette = LandmarkSilhouette.MOUNTAIN_PAGODA,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/MilfordSound.jpg?width=900",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "niagara_falls",
            name = "Niagara Falls",
            city = "Ontario / New York",
            country = "Canada & United States",
            flag = "🇨🇦",
            lat = 43.0828,
            lon = -79.0742,
            clueText = "Three thundering waterfalls connecting Lake Erie and Lake Ontario.",
            silhouette = LandmarkSilhouette.CANYON_TEMPLE,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Niagara_Falls_Rainbow_Bridge.jpg?width=900",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "matterhorn",
            name = "The Matterhorn",
            city = "Zermatt",
            country = "Switzerland",
            flag = "🇨🇭",
            lat = 45.9766,
            lon = 7.6585,
            clueText = "Iconic four-faced pyramidal Pennine Alps peak along the Swiss-Italian border.",
            silhouette = LandmarkSilhouette.MOUNTAIN_PAGODA,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Matterhorn_from_Domh%C3%BCtte.jpg?width=900",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "iguazu_falls",
            name = "Iguazu Falls",
            city = "Misiones / Paraná",
            country = "Argentina & Brazil",
            flag = "🇦🇷",
            lat = -25.6953,
            lon = -54.4367,
            clueText = "275 jungle-rimmed cascades curving into Devil's Throat canyon.",
            silhouette = LandmarkSilhouette.CANYON_TEMPLE,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Cataratas_Iguacu_Iguazu_Falls.jpg?width=900",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "ha_long_bay",
            name = "Ha Long Bay",
            city = "Quảng Ninh",
            country = "Vietnam",
            flag = "🇻🇳",
            lat = 20.9101,
            lon = 107.1839,
            clueText = "Emerald waters dotted with towering jungle-capped limestone karsts in the Gulf of Tonkin.",
            silhouette = LandmarkSilhouette.ISLAND_DOMES,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Ha_Long_Bay.jpg?width=900",
            pack = WorldLandmarkPack.NATURE_COAST,
        ),
        WorldLandmark(
            id = "mount_rushmore",
            name = "Mount Rushmore",
            city = "Black Hills, South Dakota",
            country = "United States",
            flag = "🇺🇸",
            lat = 43.8791,
            lon = -103.4591,
            clueText = "Colossal granite presidential faces sculpted high in the North American interior.",
            silhouette = LandmarkSilhouette.MOUNTAIN_RUINS,
            imageUrl = "https://commons.wikimedia.org/wiki/Special:FilePath/Mount_Rushmore_National_Memorial.jpg?width=900",
            pack = WorldLandmarkPack.SKYLINES,
        ),
    )

    fun buildGeoRounds(
        seed: Long,
        count: Int,
        pack: WorldLandmarkPack = WorldLandmarkPack.ALL,
    ): List<WorldLandmark> {
        val rng = Random(seed)
        val primaryPool = if (pack == WorldLandmarkPack.ALL) {
            WORLD_LANDMARKS
        } else {
            WORLD_LANDMARKS.filter { it.pack == pack }
        }
        val merged = primaryPool.shuffled(rng).toMutableList()
        if (merged.size < count && pack != WorldLandmarkPack.ALL) {
            merged += WORLD_LANDMARKS.filter { it !in merged }.shuffled(rng)
        }
        if (merged.isEmpty()) return emptyList()
        return merged.take(count.coerceIn(1, merged.size))
    }

    private data class FlagSpec(val country: String, val flag: String, val capital: String, val region: String)

    private val FLAG_SPECS: List<FlagSpec> = listOf(
        FlagSpec("Japan", "🇯🇵", "Tokyo", "East Asia"),
        FlagSpec("Brazil", "🇧🇷", "Brasília", "South America"),
        FlagSpec("France", "🇫🇷", "Paris", "Western Europe"),
        FlagSpec("Canada", "🇨🇦", "Ottawa", "North America"),
        FlagSpec("South Korea", "🇰🇷", "Seoul", "East Asia"),
        FlagSpec("Egypt", "🇪🇬", "Cairo", "North Africa"),
        FlagSpec("Australia", "🇦🇺", "Canberra", "Oceania"),
        FlagSpec("Norway", "🇳🇴", "Oslo", "Northern Europe"),
        FlagSpec("Argentina", "🇦🇷", "Buenos Aires", "South America"),
        FlagSpec("Italy", "🇮🇹", "Rome", "Southern Europe"),
        FlagSpec("Morocco", "🇲🇦", "Rabat", "North Africa"),
        FlagSpec("Thailand", "🇹🇭", "Bangkok", "Southeast Asia"),
        FlagSpec("Switzerland", "🇨🇭", "Bern", "Central Europe"),
        FlagSpec("Mexico", "🇲🇽", "Mexico City", "North America"),
        FlagSpec("India", "🇮🇳", "New Delhi", "South Asia"),
        FlagSpec("Iceland", "🇮🇸", "Reykjavík", "Nordic Islands"),
        FlagSpec("Peru", "🇵🇪", "Lima", "South America"),
        FlagSpec("Greece", "🇬🇷", "Athens", "Mediterranean"),
        FlagSpec("Turkey", "🇹🇷", "Ankara", "Eurasia"),
        FlagSpec("Spain", "🇪🇸", "Madrid", "Iberian Peninsula"),
        FlagSpec("Portugal", "🇵🇹", "Lisbon", "Iberian Peninsula"),
        FlagSpec("Sweden", "🇸🇪", "Stockholm", "Northern Europe"),
        FlagSpec("Iran", "🇮🇷", "Tehran", "Western Asia"),
        FlagSpec("Kenya", "🇰🇪", "Nairobi", "East Africa"),
        FlagSpec("New Zealand", "🇳🇿", "Wellington", "Oceania"),
        FlagSpec("Vietnam", "🇻🇳", "Hanoi", "Southeast Asia"),
        FlagSpec("South Africa", "🇿🇦", "Pretoria", "Southern Africa"),
        FlagSpec("United Arab Emirates", "🇦🇪", "Abu Dhabi", "Middle East"),
    )

    fun buildFlagRounds(seed: Long, count: Int): List<FlagChallengeQuestion> {
        if (FLAG_SPECS.isEmpty()) return emptyList()
        val rng = Random(seed)
        val picked = FLAG_SPECS.shuffled(rng).take(count.coerceIn(1, FLAG_SPECS.size))
        return picked.mapIndexed { idx, spec ->
            val askCapital = idx % 2 == 1
            val distractors = FLAG_SPECS.filter { it.country != spec.country }.shuffled(rng).take(3)
            val allChoices = (listOf(spec) + distractors).shuffled(rng)
            val correctIdx = allChoices.indexOfFirst { it.country == spec.country }
            if (askCapital) {
                FlagChallengeQuestion(
                    id = "flag_cap_${spec.country}_$idx",
                    country = spec.country,
                    flag = spec.flag,
                    region = spec.region,
                    prompt = "What is the capital of ${spec.country}?",
                    options = allChoices.map { it.capital },
                    correctIndex = correctIdx,
                )
            } else {
                FlagChallengeQuestion(
                    id = "flag_cnt_${spec.country}_$idx",
                    country = spec.country,
                    flag = spec.flag,
                    region = spec.region,
                    prompt = "Which country flies this flag?",
                    options = allChoices.map { it.country },
                    correctIndex = correctIdx,
                )
            }
        }
    }

    private val CURATED_MUSIC_TRIVIA: List<MusicTriviaQuestion> = listOf(
        MusicTriviaQuestion("mt1", "Pop Icons", "Which artist released the global synth-pop album 'After Hours'?", listOf("The Weeknd", "Bruno Mars", "Drake", "Post Malone"), 0),
        MusicTriviaQuestion("mt2", "Classic Rock", "Which band recorded 'Bohemian Rhapsody' in 1975?", listOf("The Beatles", "Queen", "Led Zeppelin", "Pink Floyd"), 1),
        MusicTriviaQuestion("mt3", "Electronic", "Which French duo created 'Random Access Memories' featuring 'Get Lucky'?", listOf("Justice", "M83", "Daft Punk", "Air"), 2),
        MusicTriviaQuestion("mt4", "Hip-Hop", "Which album by Kendrick Lamar won the Pulitzer Prize for Music?", listOf("To Pimp a Butterfly", "good kid, m.A.A.d city", "DAMN.", "Mr. Morale"), 2),
        MusicTriviaQuestion("mt5", "R&B", "Which singer-songwriter released 'Channel Orange' and 'Blonde'?", listOf("Frank Ocean", "Childish Gambino", "Daniel Caesar", "Miguel"), 0),
        MusicTriviaQuestion("mt6", "Sound Design", "What tempo measurement stands for 'Beats Per Minute'?", listOf("Hz", "BPM", "dBFS", "LUFS"), 1),
        MusicTriviaQuestion("mt7", "Indie & Alt", "Kevin Parker is the sole creative force behind which Australian project?", listOf("Empire of the Sun", "Tame Impala", "RÜFÜS DU SOL", "Parcels"), 1),
        MusicTriviaQuestion("mt8", "Global Beats", "Which K-pop group became the first to top the Billboard Hot 100 with 'Dynamite'?", listOf("BLACKPINK", "EXO", "BTS", "Stray Kids"), 2),
        MusicTriviaQuestion("mt9", "Latin Fusion", "Which Puerto Rican artist released 'Un Verano Sin Ti'?", listOf("Bad Bunny", "J Balvin", "Ozuna", "Daddy Yankee"), 0),
        MusicTriviaQuestion("mt10", "Studio Craft", "Lossless CD-quality audio is typically sampled at which rate?", listOf("22.05 kHz", "44.1 kHz", "88.2 kHz", "192 kHz"), 1),
        MusicTriviaQuestion("mt11", "Modern Pop", "Who won Album of the Year at the Grammys with 'Midnights' and '1989'?", listOf("Adele", "Billie Eilish", "Taylor Swift", "Dua Lipa"), 2),
        MusicTriviaQuestion("mt12", "Alt Pop", "Which duo behind 'Bad Guy' recorded the album in a bedroom studio?", listOf("Billie Eilish & Finneas", "Olivia Rodrigo & Dan Nigro", "Lorde & Jack Antonoff", "SZA & Carter Lang"), 0),
    )

    fun buildSongBlitzRounds(
        seed: Long,
        count: Int,
        partyQueue: List<PartyTrack>,
        currentTrack: PartyTrack?,
    ): List<MusicTriviaQuestion> {
        val rng = Random(seed)
        val dynamic = mutableListOf<MusicTriviaQuestion>()

        val poolTracks = (listOfNotNull(currentTrack) + partyQueue)
            .filter { it.title.isNotBlank() && it.artist.isNotBlank() }
            .distinctBy { it.videoId }
        val uniqueArtists = poolTracks.map { it.artist }.distinct()
        val fallbackArtists = listOf("Daft Punk", "The Weeknd", "Tame Impala", "Billie Eilish", "Kendrick Lamar", "Dua Lipa")

        poolTracks.shuffled(rng).take(2).forEachIndexed { idx, track ->
            val artistDistractors = (uniqueArtists + fallbackArtists)
                .filter { !it.equals(track.artist, ignoreCase = true) }
                .distinct()
                .shuffled(rng)
                .take(3)
            if (artistDistractors.size == 3) {
                val choices = (listOf(track.artist) + artistDistractors).shuffled(rng)
                val ansIdx = choices.indexOf(track.artist)
                dynamic += MusicTriviaQuestion(
                    id = "party_q_${track.videoId}_$idx",
                    category = if (track.videoId == currentTrack?.videoId) "Now Playing" else "Party Queue",
                    prompt = "Who performs \"${track.title}\" from your party session?",
                    options = choices,
                    correctIndex = ansIdx,
                    artworkUrl = track.thumbnailUrl,
                )
            }
        }

        val combined = dynamic + CURATED_MUSIC_TRIVIA.shuffled(rng)
        if (combined.isEmpty()) return emptyList()
        return combined.take(count.coerceIn(1, combined.size))
    }

    fun buildVibeRounds(seed: Long, count: Int, currentTrack: PartyTrack?): List<VibePrompt> {
        val rng = Random(seed)
        val songName = currentTrack?.title?.takeIf { it.isNotBlank() } ?: "the current track"
        val catalog = listOf(
            VibePrompt("v1", "Midnight Highway Energy", "How hard does $songName hit on a 2 AM city drive?", "Chill Drift", "Full Throttle", 74),
            VibePrompt("v2", "Main Character Entrance", "Rate the cinematic walk-in energy of $songName.", "Low-Key", "Blockbuster", 68),
            VibePrompt("v3", "Headphone Detail", "How lush are the layers & bass depth right now?", "Minimalist", "Wall of Sound", 78),
            VibePrompt("v4", "Dancefloor Gravity", "Impossible to sit still vs. cozy lounge sway?", "Sway Slow", "Peak Rave", 62),
            VibePrompt("v5", "Nostalgia Meter", "Does this sound timeless or ultra-futuristic?", "Vintage Gold", "Year 2099", 54),
            VibePrompt("v6", "Rooftop Sunset Mood", "Match your crew's sunset terrace rating for $songName.", "Rainy Cafe", "Golden Horizon", 81),
            VibePrompt("v7", "Gym / Focus Boost", "Would this power a PR set or deep-work flow?", "Dreamy", "Adrenaline", 65),
            VibePrompt("v8", "Replay Obsession", "How many times in a row could the party loop this?", "Once", "10x Repeat", 72),
        )
        if (catalog.isEmpty()) return emptyList()
        return catalog.shuffled(rng).take(count.coerceIn(1, catalog.size))
    }

    /** Generates realistic bot distance error in km based on bot personality tier. */
    fun botDistanceErrorKm(rng: Random, isExpertBot: Boolean): Double {
        return if (isExpertBot) {
            // Atlas: sharp world traveler (90 km .. 1,350 km)
            90.0 + abs(rng.nextDouble()) * 1260.0
        } else {
            // Nova: fun wild-card traveler (380 km .. 3,400 km)
            380.0 + abs(rng.nextDouble()) * 3020.0
        }
    }
}
