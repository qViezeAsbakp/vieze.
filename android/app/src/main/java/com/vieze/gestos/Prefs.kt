package com.vieze.gestos

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    fun get(ctx: Context): SharedPreferences = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    fun sensitivity(p: SharedPreferences) = p.getFloat("sens", 1f)
    fun invert(p: SharedPreferences) = p.getBoolean("invert", false)
    fun vibrate(p: SharedPreferences) = p.getBoolean("vibrate", true)
}
