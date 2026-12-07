package com.tubegate.family

import android.app.Application
import com.revenuecat.purchases.LogLevel
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration

class TubeGateApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Purchases.logLevel = LogLevel.WARN
        // Replace with your Google Play public key from RevenueCat (starts with goog_)
        Purchases.configure(
            PurchasesConfiguration.Builder(this, "goog_REPLACE_WITH_YOUR_REVENUECAT_KEY").build()
        )
    }
}