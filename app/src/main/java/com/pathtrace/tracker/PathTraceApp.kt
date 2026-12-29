package com.pathtrace.tracker

import android.app.Application
import com.pathtrace.tracker.data.TrackingPreferences
import com.pathtrace.tracker.data.TrackingRepository
import com.pathtrace.tracker.data.db.PathTraceDatabase
import com.pathtrace.tracker.data.supabase.SupabaseClient
import com.pathtrace.tracker.data.supabase.SupabaseSyncManager
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil
import java.util.concurrent.TimeUnit

class PathTraceApp : Application() {

    lateinit var database: PathTraceDatabase
        private set

    lateinit var repository: TrackingRepository
        private set

    lateinit var preferences: TrackingPreferences
        private set

    lateinit var supabaseClient: SupabaseClient
        private set

    lateinit var syncManager: SupabaseSyncManager
        private set

    override fun onCreate() {
        super.onCreate()
        database = PathTraceDatabase.getInstance(this)
        repository = TrackingRepository(database.trackingDao())
        preferences = TrackingPreferences(this)
        supabaseClient = SupabaseClient()
        syncManager = SupabaseSyncManager(supabaseClient, repository, preferences)

        // Initialize MapLibre and set a polite, unique User-Agent for OpenFreeMap requests.
        MapLibre.getInstance(this)
        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", "PathTrace/1.0 (Android; PersonalLocationTracker)")
                    .build()
                chain.proceed(request)
            }
            .build()
        HttpRequestUtil.setOkHttpClient(okHttpClient)
    }
}
