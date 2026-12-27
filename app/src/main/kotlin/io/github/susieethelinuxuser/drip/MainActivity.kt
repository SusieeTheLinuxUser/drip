package io.github.susieethelinuxuser.drip

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.susieethelinuxuser.drip.ui.DripApp
import io.github.susieethelinuxuser.drip.ui.DripViewModel

class MainActivity : ComponentActivity() {
    private val model: DripViewModel by viewModels {
        viewModelFactory { initializer { DripViewModel((application as io.github.susieethelinuxuser.drip.DripApp).repository) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { DripApp(model) }
    }

    override fun onStart() {
        super.onStart()
        model.refreshDay()
    }
}
