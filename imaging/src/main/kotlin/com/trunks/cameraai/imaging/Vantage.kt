package com.trunks.cameraai.imaging

/**
 * Where to stand and how to hold the camera for a view. The words are in the app.
 *
 * @param mm the focal length that suits it best, or null when that does not matter
 */
enum class Vantage(val mm: Int?, vararg val places: Place) {
    // Something near the camera gives a wide view depth: Canon, Sony and National Geographic all say so.
    WAVES(23, Place.SEA),
    MIRROR(23, Place.LAKE),
    FOREGROUND(23, Place.MOUNTAIN, Place.GRASS, Place.LAKE, Place.SNOW),
    SHORE(null, Place.SEA, Place.LAKE),
    LAYERS(75, Place.MOUNTAIN, Place.FOREST),
    PATH(null, Place.FOREST, Place.GRASS, Place.MOUNTAIN, Place.SNOW),
    CROWNS(15, Place.FOREST),
    LONELY(null, Place.GRASS, Place.SNOW, Place.SEA, Place.MOUNTAIN),
    THROUGH(50, Place.FLOWERS),
    ONE_FLOWER(75, Place.FLOWERS),
    TABLE_TOP(35, Place.CAFE),
    TABLE_SIDE(50, Place.CAFE),
    CORNER(15, Place.HOME, Place.CAFE),
    WINDOW_FRAME(23, Place.WINDOW, Place.HOME),
    ROAD(23, Place.STREET, Place.SPORT),
    CROWDED(75, Place.STREET, Place.NIGHT),
    PUDDLE(23, Place.STREET, Place.NIGHT, Place.BUILDING),
    FROM_ABOVE(23, Place.STAIRS),
    CLIMB(23, Place.STAIRS, Place.TEMPLE),
    FACADE(35, Place.BUILDING, Place.TEMPLE, Place.WALL),
    LOOK_UP(15, Place.BUILDING),
    GATE(null, Place.TEMPLE, Place.STREET),
    ROOF(75, Place.TEMPLE, Place.BUILDING),
    HIGH_UP(null, Place.NIGHT),
    BIG_SKY(null, Place.SUNSET),
    SILHOUETTE(50, Place.SUNSET, Place.SEA),
    ;

    companion object {
        /** What suits a place, the best first. */
        fun of(place: Place): List<Vantage> = entries.filter { place in it.places }.sortedBy { it.places.indexOf(place) }
    }
}
