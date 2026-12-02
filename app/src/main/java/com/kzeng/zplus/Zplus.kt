package com.kzeng.zplus

import android.app.Application
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import com.kzeng.zplus.player.Media3Player
import com.kzeng.zplus.util.NetworkUtils
import com.tencent.mmkv.MMKV
import java.lang.ref.WeakReference

class Zplus : Application(), ImageLoaderFactory {
    companion object {
        private var globalPlayerRef: WeakReference<Media3Player>? = null
        lateinit var instance: Zplus
            private set
        
        fun getOrCreatePlayer(application: Application): Media3Player {
            val existingPlayer = globalPlayerRef?.get()
            if (existingPlayer != null) {
                return existingPlayer
            }
            
            val newPlayer = Media3Player(application.applicationContext)
            globalPlayerRef = WeakReference(newPlayer)
            return newPlayer
        }
        
        fun releaseGlobalPlayer() {
            globalPlayerRef?.get()?.release()
            globalPlayerRef = null
        }
    }
    
    override fun onCreate() {
        super.onCreate()
        instance = this
        MMKV.initialize(this)
        NetworkUtils.setupAndroid7SSL()
    }
    
    override fun newImageLoader(): ImageLoader {
        val imageCacheDirectory = cacheDir.resolve("channel_logo_cache")
        return ImageLoader.Builder(this)
            .components {
                add(SvgDecoder.Factory())
            }
            .okHttpClient {
                if (Build.VERSION.SDK_INT == Build.VERSION_CODES.N) {
                    NetworkUtils.createHttpClient(15000, 30000, true)
                } else {
                    NetworkUtils.createHttpClient(15000, 30000, false)
                }
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(imageCacheDirectory)
                    .maxSizePercent(0.05)
                    .build()
            }
            .diskCachePolicy(coil.request.CachePolicy.ENABLED)
            .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
            .build()
    }
    
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_MODERATE) {
            releaseGlobalPlayer()
        }
    }
}
