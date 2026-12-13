package com.example.questsapp

import com.example.questsapp.ui.grain
import com.example.questsapp.ui.APP_GRAIN_ALPHA
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.questsapp.rewards.ui.MyVouchersScreen
import com.example.questsapp.rewards.ui.RewardsScreen
import org.koin.androidx.compose.koinViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.questsapp.bagcheck.BagCheckScreen
import com.example.questsapp.bracelet.BraceletScreen
import com.example.questsapp.data.QuestsViewModel
import com.example.questsapp.ui.BG
import com.example.questsapp.ui.HomeScreen
import com.example.questsapp.ui.QuestsScreen
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.example.questsapp.ui.ProofScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent { AppNav() }
    }
}

@Composable
fun AppNav() {
    val nav = rememberNavController()
    val vm: QuestsViewModel = koinViewModel()

    // imePadding: cu edge-to-edge, adjustResize nu mai micșorează singur ecranul; așa conținutul se oprește
    // deasupra tastaturii și câmpurile de text rămân vizibile (Social Link, coduri quest, PIN).
    Box(Modifier.fillMaxSize().background(BG).grain(APP_GRAIN_ALPHA).systemBarsPadding().imePadding()) {
        NavHost(navController = nav, startDestination = "home") {
            composable("home") {
                HomeScreen(
                    vm = vm,
                    onOpenQuests = { nav.navigate("quests") },
                    onOpenBagCheck = { nav.navigate("bagcheck") },
                    onOpenRewards = { nav.navigate("rewards") },
                    onOpenBracelet = { nav.navigate("bracelet") },
                )
            }
            composable("bracelet") {
                BraceletScreen(
                    vm = vm,
                    onBack = { nav.popBackStack() },
                    onOpenRewards = { nav.navigate("rewards") },
                )
            }
            composable("rewards") {
                RewardsScreen(
                    onBack = { nav.popBackStack() },
                    onOpenVouchers = { nav.navigate("vouchers") { launchSingleTop = true } },
                )
            }
            composable("vouchers") {
                MyVouchersScreen(onBack = { nav.popBackStack() })
            }
            composable("quests") {
                QuestsScreen(
                    vm = vm,
                    onOpenRoute = { route -> nav.navigate(route) },
                    onBack = { nav.popBackStack() },
                )
            }
            composable(
                route = "proof/{id}",
                arguments = listOf(navArgument("id") { type = NavType.IntType }),
            ) { entry ->
                val id = entry.arguments?.getInt("id") ?: 0
                ProofScreen(vm = vm, questId = id, onBack = { nav.popBackStack() })
            }
            composable("bagcheck") {
                Column(Modifier.fillMaxSize()) {
                    Text(
                        "← BACK",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable { nav.popBackStack() }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                    )
                    BagCheckScreen(
                        apiKey = BuildConfig.GEMINI_API_KEY,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        onResult = { r -> vm.onBagChecked(r) },
                    )
                }
            }
        }
    }
}