package com.deephousestudio.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.deephousestudio.app.model.DeepHousePreset

@Composable
fun NewProjectScreen(
    onBack: () -> Unit,
    onProjectCreated: () -> Unit
) {
    var projectName by remember { mutableStateOf("آهنگ جدید") }
    var selectedPreset by remember {
        mutableStateOf(DeepHousePreset.DEEP_HOUSE_GROOVE)
    }
    var bpm by remember { mutableIntStateOf(122) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp)
    ) {
        Text("ساخت پروژه جدید", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(20.dp))

        OutlinedTextField(
            value = projectName,
            onValueChange = { projectName = it },
            label = { Text("نام پروژه") },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(16.dp))
        Text("سبک موسیقی")

        DeepHousePreset.values().forEach { preset ->
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                RadioButton(
                    selected = selectedPreset == preset,
                    onClick = {
                        selectedPreset = preset
                        bpm = preset.defaultBpm
                    }
                )
                Text(preset.titleFa)
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("سرعت: $bpm BPM")

        Slider(
            value = bpm.toFloat(),
            onValueChange = { bpm = it.toInt() },
            valueRange = 80f..140f
        )

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = onProjectCreated,
            enabled = projectName.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("ایجاد پروژه و ورود به استودیو")
        }

        TextButton(onClick = onBack) {
            Text("بازگشت")
        }
    }
}
