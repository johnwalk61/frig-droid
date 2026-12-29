package com.walkerware.frigdroid

import android.app.Application
import coil.ImageLoader
import coil.Coil
import coil.decode.VideoFrameDecoder
import com.walkerware.frigdroid.data.FrigateClient

class FrigDroidApp : Application() {
    override fun onCreate() {
        super.onCreate()
        FrigateClient.init(this)
        val loader = ImageLoader.Builder(this)
            .okHttpClient(FrigateClient.okHttp)
            .crossfade(true)
            .components { add(VideoFrameDecoder.Factory()) }
            .build()
        Coil.setImageLoader(loader)
    }
}
