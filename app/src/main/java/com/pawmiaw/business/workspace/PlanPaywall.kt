package com.pawmiaw.business

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.revenuecat.purchases.Offering
import com.revenuecat.purchases.Package
import com.revenuecat.purchases.PackageType
import com.revenuecat.purchases.ui.revenuecatui.Paywall
import com.revenuecat.purchases.ui.revenuecatui.PaywallListener
import com.revenuecat.purchases.ui.revenuecatui.PaywallOptions
import com.revenuecat.purchases.ui.revenuecatui.utils.Resumable

//
//  One plan's paywall, drawn in RevenueCat (iOS PlanPaywall.swift; offerings `starter`, `business`
//  and `clinic`): its picture, what it includes, and paying by the month or the year. It is only
//  the screen: its button and its "Restore purchases" are answered by the app (PlanPurchase), so
//  the server still says first whether the plan can be bought and for which business. A plan with
//  no published paywall is bought from the plans page.
//

@Composable
fun PlanPaywall(offering: Offering, onBuy: (PlanCycle) -> Unit, onRestore: () -> Unit, onClose: () -> Unit) {
    val options = remember(offering) {
        PaywallOptions.Builder(dismissRequest = onClose)
            .setOffering(offering)
            .setListener(object : PaywallListener {
                override fun onPurchasePackageInitiated(rcPackage: Package, resume: Resumable) {
                    resume(false)
                    onBuy(if (rcPackage.packageType == PackageType.ANNUAL) PlanCycle.annual else PlanCycle.monthly)
                }

                override fun onRestoreInitiated(resume: Resumable) {
                    resume(false)
                    onRestore()
                }
            })
            .build()
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize()) { Paywall(options) }
    }
}
