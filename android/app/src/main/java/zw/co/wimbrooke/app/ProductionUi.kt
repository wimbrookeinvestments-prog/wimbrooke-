package zw.co.wimbrooke.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Native equivalents of the live production app's fixed header and navigation.
 * Keep these values aligned with the production HTML/CSS; do not redesign.
 */
internal object ProductionUi {
    val black = Color(0xFF090D16)
    val blue = Color(0xFF0022EE)
    val blueDark = Color(0xFF0018B0)
    val background = Color(0xFFF3F5FA)
    val surface = Color.White
    val muted = Color(0xFF64748B)
    val headerSurface = Color(0xFF111B2D)
    val headerButton = Color(0xFF18233B)
}

internal data class ProductionNavItem(val id: String, val label: String, val symbol: String)

internal fun productionBottomNavigation(role: String): List<ProductionNavItem> {
    // Mirrors the production six-item bottom navigation. Cashier hides it;
    // cashier menu entries are presented in the cashier drawer instead.
    if (role == "worker") return emptyList()
    return listOf(
        ProductionNavItem("pos", "POS Sales", "▣"),
        ProductionNavItem("cashier-history", "My Sales", "◷"),
        ProductionNavItem("ledgers", "Ledgers", "≋"),
        ProductionNavItem("orders", "Orders/PV", "▤"),
        ProductionNavItem("payroll", "Payroll", "♙"),
        ProductionNavItem("reports", "Reports", "▥")
    ).filterNot { role == "accountant" && it.id == "cashier-history" }
}

@Composable
internal fun ProductionHeader(
    onlineLabel: String,
    onMenu: () -> Unit,
    onNotifications: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(color = ProductionUi.black, modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Surface(
                onClick = onMenu,
                color = ProductionUi.headerButton,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(40.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("☰", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Wimbrooke Investments", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("PVT LTD", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.background(ProductionUi.blue, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                    Text("TIN: 2000873930", color = Color(0xFFCBD5E1), fontSize = 10.sp)
                }
            }
            Text(onlineLabel, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.background(ProductionUi.headerSurface, RoundedCornerShape(20.dp)).padding(horizontal = 8.dp, vertical = 7.dp))
            Surface(onClick = onNotifications, color = ProductionUi.headerButton, shape = RoundedCornerShape(11.dp), modifier = Modifier.size(38.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("♧", color = Color.White, fontSize = 17.sp)
                }
            }
            Surface(onClick = onSignOut, color = ProductionUi.headerButton, shape = RoundedCornerShape(11.dp), modifier = Modifier.size(38.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("⇥", color = Color.White, fontSize = 18.sp)
                }
            }
        }
    }
}

@Composable
internal fun ProductionBottomNavigation(
    role: String,
    selected: String,
    onSelect: (String) -> Unit
) {
    val items = productionBottomNavigation(role)
    if (items.isEmpty()) return
    Surface(color = ProductionUi.surface, shadowElevation = 4.dp) {
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            items.forEach { item ->
                val active = item.id == selected
                Column(
                    modifier = Modifier.weight(1f).padding(horizontal = 1.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    androidx.compose.material3.TextButtonCompat(
                        label = item.symbol,
                        active = active,
                        onClick = { onSelect(item.id) }
                    )
                    Text(item.label, color = if (active) ProductionUi.blue else ProductionUi.muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
