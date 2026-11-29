package com.github.libretube.db

import androidx.room.AutoMigration
import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.TypeConverters
import com.github.libretube.db.dao.DownloadDao
import com.github.libretube.db.dao.LocalPlaylistsDao
import com.github.libretube.db.dao.LocalSubscriptionDao
import com.github.libretube.db.dao.SearchHistoryDao
import com.github.libretube.db.dao.SeriesDao
import com.github.libretube.db.dao.SeriesVideoDao
import com.github.libretube.db.dao.SubscriptionGroupsDao
import com.github.libretube.db.dao.SubscriptionsFeedDao
import com.github.libretube.db.dao.WatchHistoryDao
import com.github.libretube.db.dao.WatchPositionDao
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadChapter
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadPlaylist
import com.github.libretube.db.obj.DownloadPlaylistVideosCrossRef
import com.github.libretube.db.obj.DownloadSponsorBlockSegment
import com.github.libretube.db.obj.LocalPlaylist
import com.github.libretube.db.obj.LocalPlaylistItem
import com.github.libretube.db.obj.LocalSubscription
import com.github.libretube.db.obj.SearchHistoryItem
import com.github.libretube.db.obj.Series
import com.github.libretube.db.obj.SeriesVideo
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.db.obj.SubscriptionsFeedItem
import com.github.libretube.db.obj.WatchHistoryItem
import com.github.libretube.db.obj.WatchPosition

@Database(
    entities =
        [
            WatchHistoryItem::class,
            WatchPosition::class,
            SearchHistoryItem::class,
            LocalSubscription::class,
            Series::class,
            SeriesVideo::class,
            LocalPlaylist::class,
            LocalPlaylistItem::class,
            Download::class,
            DownloadItem::class,
            DownloadChapter::class,
            DownloadSponsorBlockSegment::class,
            DownloadPlaylist::class,
            DownloadPlaylistVideosCrossRef::class,
            SubscriptionGroup::class,
            SubscriptionsFeedItem::class,
        ],
    version = 27,
    autoMigrations =
        [
            AutoMigration(from = 7, to = 8),
            AutoMigration(from = 8, to = 9),
            AutoMigration(from = 9, to = 10),
            AutoMigration(from = 10, to = 11),
            AutoMigration(from = 16, to = 17),
            AutoMigration(from = 18, to = 19),
            AutoMigration(from = 19, to = 20),
            AutoMigration(from = 20, to = 21),
            AutoMigration(from = 23, to = 24, spec = DatabaseMigrations.MIGRATION_23_24::class),
            AutoMigration(from = 24, to = 25),
            AutoMigration(from = 25, to = 26),
            AutoMigration(from = 26, to = 27, spec = DatabaseMigrations.MIGRATION_26_27::class),
        ],
)
@TypeConverters(Converters::class)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    /** Watch History */
    abstract fun watchHistoryDao(): WatchHistoryDao

    /** Watch Positions */
    abstract fun watchPositionDao(): WatchPositionDao

    /** Search History */
    abstract fun searchHistoryDao(): SearchHistoryDao

    /** Local Subscriptions */
    abstract fun localSubscriptionDao(): LocalSubscriptionDao

    /** Series (followed playlists) and their videos */
    abstract fun seriesDao(): SeriesDao

    abstract fun seriesVideoDao(): SeriesVideoDao

    /** Local playlists */
    abstract fun localPlaylistsDao(): LocalPlaylistsDao

    /** Downloads */
    abstract fun downloadDao(): DownloadDao

    /** Subscription groups */
    abstract fun subscriptionGroupsDao(): SubscriptionGroupsDao

    /** Locally cached subscription feed */
    abstract fun feedDao(): SubscriptionsFeedDao
}

// Room KSP generates actual AppDatabaseConstructor implementations for Android and JVM targets.
@Suppress("KotlinNoActualForExpect", "NO_ACTUAL_FOR_EXPECT")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}
