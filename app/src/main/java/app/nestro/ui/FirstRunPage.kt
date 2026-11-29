package app.nestro.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nestro.R

/**
 * P0 验收补：06 首开页（设计图 06-first-run，Adrian 定版）。
 * 首次打开只问两件事：给助手起个名字、给它第一件工作；模型 Key 在第一次派活时再填，不堵门。
 * 名字写进 assistant_display_name_v1（默认「小轩」），完成标记写进 first_run_done_v1。
 */
fun firstRunAssistantName(input: String): String = input.trim().ifBlank { "小轩" }

@Composable
fun FirstRunPage(onStart: (name: String, firstTask: String) -> Unit) {
    var name by remember { mutableStateOf("小轩") }
    var firstTask by remember { mutableStateOf("") }
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .imePadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(58.dp))
        Image(
            painter = painterResource(R.drawable.nestro_logo_capybara_blue),
            contentDescription = "Nestro",
            modifier = Modifier
                .size(96.dp)
                .shadow(14.dp, RoundedCornerShape(26.dp))
                .clip(RoundedCornerShape(26.dp)),
            contentScale = ContentScale.Crop
        )
        Spacer(Modifier.height(20.dp))
        Text(
            "先给你的助手起个名字",
            style = MaterialTheme.typography.headlineSmall,
            color = Ink,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(9.dp))
        Text(
            "再给它一件工作，就能开始了。\n电话、技能、连接这些，用到再开。",
            style = MaterialTheme.typography.bodyMedium,
            color = Muted,
            textAlign = TextAlign.Center,
            lineHeight = 22.sp
        )
        Spacer(Modifier.height(28.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
            Text("它的名字", style = MaterialTheme.typography.bodyMedium, color = Muted)
            Spacer(Modifier.height(9.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(20) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Ink,
                    unfocusedBorderColor = Ink,
                    focusedTextColor = Ink,
                    unfocusedTextColor = Ink,
                    cursorColor = Ink
                )
            )
        }
        Spacer(Modifier.height(24.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
            Text("第一件工作", style = MaterialTheme.typography.bodyMedium, color = Muted)
            Spacer(Modifier.height(9.dp))
            OutlinedTextField(
                value = firstTask,
                onValueChange = { firstTask = it.take(500) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = false,
                minLines = 2,
                placeholder = { Text("比如：每天早上帮我整理行业资讯", color = Color(0xFFB0B0B0)) },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Ink,
                    unfocusedBorderColor = Color(0xFFE4E4E4),
                    focusedTextColor = Ink,
                    unfocusedTextColor = Ink,
                    cursorColor = Ink
                )
            )
        }
        Spacer(Modifier.height(32.dp))
        Button(
            onClick = { onStart(firstRunAssistantName(name), firstTask.trim()) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(15.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.White)
        ) {
            Text(
                "开始",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
        Spacer(Modifier.height(15.dp))
        Text(
            "模型 Key 在第一次派活时再填，不堵门",
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFFC2C2C2),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(28.dp))
    }
}
