package com.deephousestudio.app.ui.navigation

sealed class Screen(val route: String) {
    data object Home : Screen("home")
    data object NewProject : Screen("new_project")
    data object MainStudio : Screen("main_studio")
    data object VoiceIdeas : Screen("voice_ideas")
}
