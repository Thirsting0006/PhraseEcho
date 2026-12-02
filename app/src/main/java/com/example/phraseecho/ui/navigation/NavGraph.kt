package com.example.phraseecho.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
// Phase 130.11: Import tween and fade for forceful animation disabling
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import com.example.phraseecho.ui.screens.HomeScreen
import com.example.phraseecho.ui.screens.ReviewScreen
import com.example.phraseecho.ui.screens.SettingsScreen
import com.example.phraseecho.ui.screens.StatisticsScreen

@Composable
fun NavGraph(
    navController: NavHostController = rememberNavController()
) {
    NavHost(
        navController = navController,
        startDestination = "home",
        // Phase 130.11: Use tween(0) instead of None (more forceful, community verified)
        enterTransition = { fadeIn(animationSpec = tween(0)) },
        exitTransition = { fadeOut(animationSpec = tween(0)) },
        popEnterTransition = { fadeIn(animationSpec = tween(0)) },
        popExitTransition = { fadeOut(animationSpec = tween(0)) }
    ) {
        composable("home") {
            HomeScreen(
                onNavigateToReview = {
                    navController.navigate("review") {
                        launchSingleTop = true
                    }
                },
                onNavigateToSettings = {
                    navController.navigate("settings") {
                        launchSingleTop = true
                    }
                }
            )
        }
        composable("review") {
            ReviewScreen(
                onNavigateBack = {
                    navController.popBackStack()
                },
                onNavigateToStatistics = {
                    navController.navigate("statistics") {
                        launchSingleTop = true
                    }
                }
            )
        }
        // Statistics screen route
        composable("statistics") {
            StatisticsScreen(
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }
        composable("settings") {
            SettingsScreen(
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }
    }
}
