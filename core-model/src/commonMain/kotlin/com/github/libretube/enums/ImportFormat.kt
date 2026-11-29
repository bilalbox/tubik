package com.github.libretube.enums

enum class ImportFormat(val fileExtension: String) {
    NEWPIPE("json"),
    FREETUBE("db"),
    YOUTUBECSV("csv"),
    YOUTUBEJSON("json"),
    PIPED("json"),
    URLSORIDS("txt"),
}
