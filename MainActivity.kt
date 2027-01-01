package com.slide.wallpaper

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 28, 28, 28)
            setBackgroundColor(0xFF07101F.toInt())
        }
        val title = TextView(this).apply {
            text = "SLIDE"
            textSize = 34f
            setTextColor(0xFFEAF7FF.toInt())
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "S15 INTERACTIVE DRIFT WALLPAPER\nDrag across the wallpaper to steer the car."
            textSize = 14f
            setTextColor(0xFF9BB8CC.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 28)
        }
        val apply = Button(this).apply {
            text = "Set live wallpaper"
            setOnClickListener {
                val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                    putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                        ComponentName(this@MainActivity, SlideWallpaperService::class.java))
                }
                startActivity(intent)
            }
        }
        root.addView(title)
        root.addView(subtitle)
        root.addView(apply)
        setContentView(root)
    }
}
