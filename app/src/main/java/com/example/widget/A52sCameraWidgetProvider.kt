package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R

class A52sCameraWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_a52s_procam)
            views.setOnClickPendingIntent(R.id.widget_btn_pro, launchIntent(context, "PRO", 101))
            views.setOnClickPendingIntent(R.id.widget_btn_hdr, launchIntent(context, "HDR10", 102))
            views.setOnClickPendingIntent(R.id.widget_btn_video, launchIntent(context, "VIDEO", 103))
            views.setOnClickPendingIntent(R.id.widget_btn_isp, launchIntent(context, "ISP", 104))
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    private fun launchIntent(context: Context, actionMode: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_LAUNCH_MODE, actionMode)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val EXTRA_LAUNCH_MODE = "extra_launch_mode"
    }
}
