package br.com.vaptvupt.app;

import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import androidx.activity.EdgeToEdge;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        registerPlugin(VaptVoicePlugin.class);
        registerPlugin(VaptCameraPlugin.class);
        registerPlugin(VaptOverlayPlugin.class);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        // chamada por cima de tudo (base do app nativo): ao ser
        // trazido pela sobreposicao, aparece mesmo com a tela
        // bloqueada e acende a tela, igual a uma ligacao
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                            | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
}
