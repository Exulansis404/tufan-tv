package live.tufan.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import live.tufan.app.data.Catalog
import live.tufan.app.data.Store
import live.tufan.app.net.Http

class App : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        instance = this
        live.tufan.app.util.Diag.install(this)
        Store.init(this)
        Thread { live.tufan.app.util.DeviceCaps.init(this) }.start()
        live.tufan.app.data.HomeCache.init(this)
        Catalog.init()
        live.tufan.app.data.CastLink.start(this)
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient(Http.imageClient)
            .crossfade(true)
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.20).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("img"))
                    .maxSizeBytes(200L * 1024 * 1024)
                    .build()
            }
            .respectCacheHeaders(false)
            .build()

    companion object {
        lateinit var instance: App
            private set
    }
}
