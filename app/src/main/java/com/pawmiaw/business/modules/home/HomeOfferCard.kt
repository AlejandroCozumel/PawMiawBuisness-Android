package com.pawmiaw.business.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import com.pawmiaw.business.*

/**
 * The one small card a Free business sees on Home (iOS HomeOfferCard.swift), and only when the
 * server says so (`offer.card`, PlanOffer): bring the team in, once the business is being used, or
 * the files are almost full. Closed, it stays away for a month on every device.
 */
@Composable
fun HomeOfferCard(offer: PlanOffer, onClose: () -> Unit) {
    val storage = offer.card == "storage"
    val locale = appLocale
    val used = offer.storage?.usedBytes ?: 0
    val room = offer.storage?.limitBytes ?: (1L shl 30)
    val trial = offer.freeDays
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(Theme.wash(if (storage) Theme.mango else Hue.sky.color, if (storage) 24.0 else 32.0), RoundedCornerShape(Theme.cardRadius)),
    ) {
        val picture = (maxWidth * 0.44f).coerceAtMost(260.dp)
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = if (storage) 16.dp else 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f).padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (storage) L("Your files are almost full") else L("Bring your team in"), Modifier.padding(end = if (storage) 32.dp else 0.dp), style = Theme.heading(20), color = Theme.inkStrong)
                Text(
                    if (storage) LF("%1\$@ of %2\$@", PlanLimit.bytes(used, locale), PlanLimit.bytes(room, locale))
                    else if (trial != null) LF("%d days free. No card.", trial.days)
                    else LF("From %@ a month", PlanCatalog.usd(PlanCatalog.plans.first().monthly)),
                    style = Theme.text(15), color = Theme.inkMuted,
                )
                if (storage) ProgressBar(value = used.toDouble() / maxOf(1, room), height = 10.dp, track = Theme.surface, fill = Theme.mango, modifier = Modifier.padding(vertical = 8.dp))
                PMButton(
                    if (storage) L("See my files") else if (trial != null) L("Try it") else L("See the plans"),
                    size = ButtonSize.compact, modifier = Modifier.padding(top = 8.dp),
                ) {
                    PlanLimitCenter.show(
                        if (storage) PlanLimit(code = "storage_limit_reached", plan = "free", limit = room, current = used)
                        else PlanLimit.seats("free", 1),
                    )
                }
            }
            if (!storage) Image(painterResource(PlanArt.crew.image), contentDescription = null, contentScale = ContentScale.FillWidth, modifier = Modifier.width(picture))
        }
        Box(Modifier.align(Alignment.TopEnd).size(48.dp).plainButton(label = L("Close"), onClick = onClose), contentAlignment = Alignment.Center) {
            Glyph("x", 18.dp, tint = Theme.inkMuted)
        }
    }
}
