package ar.edu.dai.robotmonitor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import ar.edu.dai.robotmonitor.local.RobotDatabase
import ar.edu.dai.robotmonitor.mock.MockSettings
import ar.edu.dai.robotmonitor.presentation.RobotViewModel
import ar.edu.dai.robotmonitor.remote.ApiClient
import ar.edu.dai.robotmonitor.repository.RoomRobotRepository
import ar.edu.dai.robotmonitor.ui.RobotRoute

class MainActivity : ComponentActivity() {
    private val robotViewModel: RobotViewModel by viewModels {
        val context = applicationContext
        RobotViewModel.factory(
            RoomRobotRepository(RobotDatabase.get(context), ApiClient(MockSettings(context)))
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val viewModel = robotViewModel
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF174C72))) {
                RobotRoute(viewModel)
            }
        }
    }
}
