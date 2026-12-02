package com.rafa.carhome;

import android.app.Activity;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Tela mostrada quando o Car Home e aberto pela lista de plugins do Torque Pro. */
public class TorquePluginActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 32);
        l.setPadding(p, p, p, p);
        l.addView(Ui.text(this, "Car Home", 32, Ui.TEXT, true));
        TextView t = Ui.text(this,
            "\nO Car Home lê velocidade, rotação, temperatura do motor e tensão da bateria do Torque Pro "
            + "e mostra na tela inicial.\n\nDeixe o Torque Pro conectado ao adaptador OBD2. "
            + "Não há nada para configurar aqui.", 18, Ui.MUTED, false);
        t.setLineSpacing(0, 1.2f);
        l.addView(t);
        setContentView(l);
    }
}
