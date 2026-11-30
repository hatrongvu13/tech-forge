package com.htv.techforge

import android.app.Application
import android.content.Context
import com.htv.techforge.api.Http
import com.htv.techforge.api.OkHttpTransport
import com.htv.techforge.auth.KeystoreRefreshTokenStore
import com.htv.techforge.auth.Session
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

/** Các đối tượng dùng chung toàn app. Tạo một lần, giữ suốt vòng đời tiến trình. */
class AppContainer(context: Context) {

    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS) // tổng thời gian một lời gọi, khớp timeout 15 giây của web
        .build()

    val session = Session(
        http = Http(OkHttpTransport(okHttp), BuildConfig.API_BASE_URL),
        store = KeystoreRefreshTokenStore(context),
        // SupervisorJob: lỗi của một lần làm mới không kéo sập phạm vi dùng chung.
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )
}

class TechForgeApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
