package app.taplock.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import app.taplock.R
import app.taplock.data.AppData
import app.taplock.ui.Nav
import kotlinx.coroutines.launch

/** Home / Stats / Settings, switched with the bottom bar or by swiping left and right. */
@Composable
fun MainTabs(data: AppData, now: Long, accessibilityOn: Boolean, nav: Nav) {
    val pager = rememberPagerState(initialPage = nav.tab) { 3 }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { nav.tab = it } }
    // Back from Stats or Settings returns to Home first, like most tabbed apps.
    BackHandler(enabled = pager.currentPage != 0) { scope.launch { pager.animateScrollToPage(0) } }

    val tabs = listOf(
        "Home" to Icons.Filled.Home,
        "Stats" to ImageVector.vectorResource(R.drawable.ic_insights),
        "Settings" to Icons.Filled.Settings,
    )
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                tabs.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = pager.targetPage == i,
                        onClick = { scope.launch { pager.animateScrollToPage(i) } },
                        icon = { Icon(icon, contentDescription = null) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { padding ->
        HorizontalPager(
            state = pager,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding),
            beyondViewportPageCount = 1,
        ) { page ->
            when (page) {
                0 -> HomeScreen(data, now, accessibilityOn, nav)
                1 -> InsightsScreen(data, now)
                else -> SettingsScreen(nav, data)
            }
        }
    }
}
