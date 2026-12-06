package com.controleretro.gamepad;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Usada na TV box: pede para a box ficar visível por 5 minutos,
 * para o celular encontrá-la na lista do app.
 */
public class Visivel extends Activity {
    @Override
    protected void onCreate(Bundle salvo) {
        super.onCreate(salvo);
        Intent pedido = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
        pedido.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300);
        // Na TV box existem duas telas para isso; usa a da TV para não abrir "Complete a ação usando".
        Intent daTv = new Intent(pedido).setClassName("com.android.tv.settings",
                "com.android.tv.settings.accessories.BluetoothRequestPermissionActivity");
        try {
            try {
                startActivityForResult(daTv, 1);
            } catch (android.content.ActivityNotFoundException semTv) {
                startActivityForResult(pedido, 1);
            }
        } catch (Exception e) {
            Toast.makeText(this, "Não deu para deixar a box visível: " + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @Override
    protected void onActivityResult(int pedido, int resultado, Intent dados) {
        if (resultado != RESULT_CANCELED) {
            Toast.makeText(this,
                    "TV box visível por 5 minutos. No celular, abra o Controle Retro e toque em Conectar.",
                    Toast.LENGTH_LONG).show();
        }
        finish();
    }
}
