package com.example.salibandystreamingapp.presentation.cameraphone

import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.salibandystreamingapp.domain.panorama.RemoteCameraState

/**
 * Screen for the second phone of the panorama rig. It doesn't stream to YouTube;
 * it sends its camera to the main phone over Wi-Fi.
 */
@Composable
fun CameraPhoneScreen(
    onNavigateBack: () -> Unit,
    viewModel: CameraPhoneViewModel = hiltViewModel(),
) {
    val st by viewModel.state.collectAsState()
    val context = LocalContext.current

    // Keep the screen on while sending — standby would kill the camera and the link.
    DisposableEffect(st.sending) {
        val window = (context as? android.app.Activity)?.window
        if (st.sending) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val callback = remember {
            object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) = viewModel.onSurfaceReady(holder.surface)
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
                override fun surfaceDestroyed(holder: SurfaceHolder) = viewModel.onSurfaceDestroyed()
            }
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx -> SurfaceView(ctx).apply { holder.addCallback(callback) } },
        )

        Column(
            modifier = Modifier
                .statusBarsPadding()
                .padding(12.dp)
                .width(340.dp)
                .background(Color(0xCC000000), RoundedCornerShape(10.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { viewModel.stop(); onNavigateBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Text("Camera phone (panorama)", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            Text(
                "Mount both phones side by side on the tripod. On the main phone, open PANO on the " +
                    "streaming screen and type its address here.",
                color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp,
            )
            OutlinedTextField(
                value = st.host,
                onValueChange = viewModel::onHostChange,
                label = { Text("Main phone IP address") },
                singleLine = true,
                enabled = !st.sending,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedLabelColor = Color.White, unfocusedLabelColor = Color.White.copy(alpha = 0.7f),
                ),
            )
            if (st.sending) {
                Button(onClick = viewModel::stop, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))) {
                    Text("Stop sending")
                }
            } else {
                Button(onClick = viewModel::start) { Text("Start sending") }
            }
            val status = when (st.linkState) {
                RemoteCameraState.CONNECTED -> "● Connected — sending video" to Color(0xFF4CAF50)
                RemoteCameraState.WAITING -> "● Connecting… (retrying every 2 s)" to Color(0xFFFFC107)
                RemoteCameraState.ERROR -> "● Camera/encoder error" to Color(0xFFF44336)
                RemoteCameraState.IDLE -> "● Not sending" to Color.Gray
            }
            Text(status.first, color = status.second, fontSize = 13.sp)
            st.error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 12.sp) }
        }
    }
}
