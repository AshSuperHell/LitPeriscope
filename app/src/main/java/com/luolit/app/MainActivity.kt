package com.luolit.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luolit.app.data.Store
import com.luolit.app.ui.LitKbApp
import com.luolit.app.ui.TaskViewModel

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = Store(applicationContext)
        com.luolit.app.widget.ScheduleWidget.refresh(applicationContext)

        setContent {
            val vm: TaskViewModel = viewModel(factory = TaskViewModel.factory(store))
            val state by vm.state.collectAsState()
            LitKbApp(state = state, vm = vm)
        }
    }
}
