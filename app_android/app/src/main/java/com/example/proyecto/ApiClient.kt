package com.example.proyecto

import android.content.Context
import com.android.volley.RequestQueue
import com.android.volley.toolbox.Volley
import java.net.CookieHandler
import java.net.CookieManager
import java.net.CookiePolicy

object ApiClient {
    // Ajusta esta URL cuando uses emulador, IP de red local o servidor habilitado
    const val BASE_URL = "http://10.32.157.28:8012/monitoreo_api/"
    //const val BASE_URL = "http://172.26.160.245:8012/monitoreo_api/"

    @Volatile
    private var queue: RequestQueue? = null

    fun getQueue(context: Context): RequestQueue {
        return queue ?: synchronized(this) {
            if (CookieHandler.getDefault() == null) {
                val cookieManager = CookieManager().apply {
                    setCookiePolicy(CookiePolicy.ACCEPT_ALL)
                }
                CookieHandler.setDefault(cookieManager)
            }
            queue ?: Volley.newRequestQueue(context.applicationContext).also { queue = it }
        }
    }
}