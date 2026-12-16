package com.vieze.gestos

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    fun get(ctx: Context): SharedPreferences = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    fun sensitivity(p: SharedPreferences) = p.getFloat("sens", 1f)
    fun mode(p: SharedPreferences) = if (p.getString("mode", "MANOS") == "CARA") Mode.CARA else Mode.MANOS
    fun cursor(p: SharedPreferences) = p.getBoolean("cursor", false)
    fun pinch(p: SharedPreferences) = p.getBoolean("pinch", true)
    fun vibrate(p: SharedPreferences) = p.getBoolean("vibrate", true)
}
