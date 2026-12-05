package com.deephousestudio.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun HomeScreen(
    onNewProject: () -> Unit,
    onOpenVoiceIdeas: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("Deep House Studio", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(32.dp))

        Button(
            onClick = onNewProject,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("ساخت پروژه جدید")
        }

        Spacer(modifier = Modifier.height(16.dp))

        OutlinedButton(
            onClick = onOpenVoiceIdeas,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("ضبط ایده صوتی")
        }
    }
}
