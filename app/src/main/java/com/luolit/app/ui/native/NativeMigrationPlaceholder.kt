package com.luolit.app.ui.native

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.component.LitCard
import com.luolit.app.core.designsystem.component.LitSectionHeader

/** 迁移期占位页：明确告知功能尚未原生化，不伪装成已完成页面。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NativeMigrationPlaceholder(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(title = { Text(title) })
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            LitCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LitSectionHeader(
                        title = "原生页面迁移中",
                        subtitle = "旧 Web 界面已移除",
                    )
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
