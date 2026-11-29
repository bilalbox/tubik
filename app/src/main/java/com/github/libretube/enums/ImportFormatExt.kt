package com.github.libretube.enums

import androidx.annotation.StringRes
import com.github.libretube.R

@get:StringRes
val ImportFormat.value: Int
    get() =
        when (this) {
            ImportFormat.NEWPIPE -> R.string.import_format_newpipe
            ImportFormat.FREETUBE -> R.string.import_format_freetube
            ImportFormat.YOUTUBECSV -> R.string.import_format_youtube_csv
            ImportFormat.YOUTUBEJSON -> R.string.youtube
            ImportFormat.PIPED -> R.string.import_format_piped
            ImportFormat.URLSORIDS -> R.string.import_format_list_of_urls
        }
