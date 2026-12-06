package com.controleretro.gamepad;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Usada na TV box: esquece todos os celulares pareados (o controle remoto fica).
 * Serve para recomeçar o pareamento, por exemplo depois de atualizar o app.
 */
public class Esquecer extends Activity {
    @Override
    protected void onCreate(Bundle salvo) {
        super.onCreate(salvo);
        int n = 0;
        StringBuilder falhas = new StringBuilder();
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt != null) {
            for (BluetoothDevice d : bt.getBondedDevices()) {
                BluetoothClass c = d.getBluetoothClass();
                boolean celular = c != null && c.getMajorDeviceClass() == BluetoothClass.Device.Major.PHONE;
                if (!celular) continue;
                try {
                    Object ok = d.getClass().getMethod("removeBond").invoke(d);
                    if (Boolean.TRUE.equals(ok)) n++;
                    else falhas.append(' ').append(d.getName());
                } catch (Exception e) {
                    falhas.append(' ').append(d.getName()).append(" (").append(e.getClass().getSimpleName()).append(')');
                }
            }
        }
        String msg = n == 0 && falhas.length() == 0
                ? "Nenhum celular pareado."
                : n + " celular(es) esquecido(s). No celular, esqueça também a W2 no Bluetooth e pareie de novo.";
        if (falhas.length() > 0) msg += " Não deu para esquecer:" + falhas;
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        finish();
    }
}
