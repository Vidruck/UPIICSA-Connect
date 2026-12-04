package mx.ipn.upiicsa.connect.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import mx.ipn.upiicsa.connect.android.ui.AndroidConnectionPanelScreen
import mx.ipn.upiicsa.connect.android.viewmodel.AndroidConnectionViewModel
import mx.ipn.upiicsa.connect.shared.model.ConnectionStatus

/**
 * Actividad única de la app: obtiene el ViewModel con ciclo de vida y monta la vista Compose principal.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: AndroidConnectionViewModel by viewModels { AndroidConnectionViewModel.Factory }

    /**
     * Crea la jerarquía Compose enlazando la vista con el ViewModel provisto por la fábrica MVVM.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            /**
             * Con un ordenador enlazado, «Atrás» lleva la app a segundo plano en lugar de destruirla, para que el enlace
             * siga activo en el servicio en primer plano; sin enlace se comporta como siempre.
             */
            override fun handleOnBackPressed() {
                if (viewModel.uiState.value.status == ConnectionStatus.CONNECTED) {
                    moveTaskToBack(true)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
        setContent {
            AndroidConnectionPanelScreen(viewModel = viewModel)
        }
    }

    /**
     * Vuelve a consultar los permisos del sistema, por ejemplo al regresar de los ajustes de acceso a notificaciones.
     */
    override fun onResume() {
        super.onResume()
        viewModel.refreshSystemAccess()
    }
}
