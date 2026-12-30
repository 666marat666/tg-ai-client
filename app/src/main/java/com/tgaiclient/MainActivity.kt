package com.tgaiclient

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.tgaiclient.tdlib.AuthUiState
import com.tgaiclient.ui.auth.AuthScreen
import com.tgaiclient.ui.auth.AuthViewModel
import com.tgaiclient.ui.chat.ChatScreen
import com.tgaiclient.ui.chat.ChatViewModel
import com.tgaiclient.ui.chats.ChatListScreen
import com.tgaiclient.ui.chats.ChatListViewModel
import com.tgaiclient.ui.settings.SettingsScreen
import com.tgaiclient.ui.settings.SettingsViewModel
import com.tgaiclient.ui.theme.BgDark
import com.tgaiclient.ui.theme.TgAiClientTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as TgAiApplication
        app.tdLibManager.ensureStarted()

        setContent {
            TgAiClientTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = BgDark
                ) {
                    TgAiRoot(app = app)
                }
            }
        }
    }
}

@Composable
private fun TgAiRoot(app: TgAiApplication) {
    val authState by app.tdLibManager.authState.collectAsState()

    if (authState != AuthUiState.Ready) {
        val authVm: AuthViewModel = viewModel()
        AuthScreen(viewModel = authVm)
        return
    }

    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = "chats"
    ) {
        composable("chats") {
            val vm: ChatListViewModel = viewModel()
            ChatListScreen(
                viewModel = vm,
                onOpenChat = { chatId -> navController.navigate("chat/$chatId") },
                onOpenSettings = { navController.navigate("settings") }
            )
        }

        composable(
            route = "chat/{chatId}",
            arguments = listOf(navArgument("chatId") { type = NavType.LongType })
        ) { backStackEntry ->
            val chatId = backStackEntry.arguments?.getLong("chatId") ?: return@composable
            val application = LocalContext.current.applicationContext as TgAiApplication
            val vm: ChatViewModel = viewModel(
                key = "chat_$chatId",
                factory = ChatViewModel.Factory(application, chatId)
            )
            ChatScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }

        composable("settings") {
            val vm: SettingsViewModel = viewModel()
            SettingsScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
