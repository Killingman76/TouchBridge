
package com.touchbridge;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.util.UUID;

public class MainActivity extends Activity {

    private static final UUID SPP_UUID =
        UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private TextView status;
    private Handler handler = new Handler();

    private volatile OutputStream activeOutput;
    private final Object outputLock = new Object();

    private LocalServerSocket usbServer;
    private BluetoothServerSocket bluetoothServer;

    private boolean dragging = false;
    private boolean scrolling = false;

    private float lastX;
    private float lastY;
    private float lastScrollY;

    private int activePointerId = -1;

    private Runnable pendingClick;

    private void updateStatus(final String message) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                status.setText(message);
            }
        });
    }

    private void send(String message) {
        synchronized (outputLock) {
            try {
                if (activeOutput != null) {
                    activeOutput.write(
                        (message + "\n").getBytes("UTF-8")
                    );
                    activeOutput.flush();
                }
            } catch (Exception e) {
                activeOutput = null;
                updateStatus("Соединение потеряно");
            }
        }
    }

    private void setConnection(OutputStream output) {
        synchronized (outputLock) {
            activeOutput = output;
        }
        updateStatus("ПК подключён");
    }

    private void clearConnection(OutputStream output) {
        synchronized (outputLock) {
            if (activeOutput == output) {
                activeOutput = null;
            }
        }
        updateStatus("Ожидание подключения");
    }

    private void startUsbServer() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    usbServer = new LocalServerSocket("touchbridge");

                    while (true) {
                        final LocalSocket socket = usbServer.accept();
                        final OutputStream output = socket.getOutputStream();

                        setConnection(output);

                        try {
                            InputStream input = socket.getInputStream();
                            while (input.read() != -1) {
                            }
                        } catch (Exception e) {
                        }

                        clearConnection(output);

                        try {
                            socket.close();
                        } catch (Exception e) {
                        }
                    }
                } catch (Exception e) {
                    updateStatus("Ошибка USB-сервера");
                }
            }
        }, "TouchBridge-USB").start();
    }

    private void startBluetoothServer() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                BluetoothAdapter adapter =
                    BluetoothAdapter.getDefaultAdapter();

                if (adapter == null) {
                    updateStatus("Bluetooth недоступен");
                    return;
                }

                try {
                    bluetoothServer =
                        adapter.listenUsingRfcommWithServiceRecord(
                            "TouchBridge", SPP_UUID
                        );

                    while (true) {
                        BluetoothSocket socket =
                            bluetoothServer.accept();

                        OutputStream output = socket.getOutputStream();
                        setConnection(output);

                        try {
                            InputStream input = socket.getInputStream();
                            while (input.read() != -1) {
                            }
                        } catch (Exception e) {
                        }

                        clearConnection(output);

                        try {
                            socket.close();
                        } catch (Exception e) {
                        }
                    }
                } catch (Exception e) {
                    updateStatus("Bluetooth не запущен. Проверь его настройки");
                }
            }
        }, "TouchBridge-Bluetooth").start();
    }

    private void cancelPendingClick() {
        if (pendingClick != null) {
            handler.removeCallbacks(pendingClick);
            pendingClick = null;
        }
    }

    private void handleTap() {
        if (pendingClick != null) {
            cancelPendingClick();
            send("RIGHT");
        } else {
            pendingClick = new Runnable() {
                @Override
                public void run() {
                    send("CLICK");
                    pendingClick = null;
                }
            };

            handler.postDelayed(pendingClick, 300);
        }
    }

    private void releaseDrag() {
        if (dragging) {
            send("UP");
            dragging = false;
        }
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setPadding(20, 20, 20, 20);

        TextView title = new TextView(this);
        title.setText("TouchBridge");
        title.setTextSize(28);
        title.setGravity(Gravity.CENTER);

        status = new TextView(this);
        status.setText("Запуск серверов...");
        status.setTextSize(17);
        status.setGravity(Gravity.CENTER);

        final TextView touchpad = new TextView(this);
        touchpad.setText("Область управления мышью");
        touchpad.setTextSize(20);
        touchpad.setGravity(Gravity.CENTER);
        touchpad.setBackgroundColor(0xFFE0E0E0);

        layout.addView(title);
        layout.addView(status);

        LinearLayout.LayoutParams params =
            new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0, 1
            );

        layout.addView(touchpad, params);
        setContentView(layout);

        startUsbServer();
        startBluetoothServer();

        touchpad.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent event) {

                int action = event.getActionMasked();
                int index = event.getActionIndex();

                if (action == MotionEvent.ACTION_DOWN) {
                    activePointerId = event.getPointerId(0);
                    lastX = event.getX(0);
                    lastY = event.getY(0);
                    dragging = false;
                    scrolling = false;
                    return true;
                }

                if (action == MotionEvent.ACTION_POINTER_DOWN) {
                    if (event.getPointerCount() >= 2) {
                        releaseDrag();
                        scrolling = true;

                        cancelPendingClick();

                        lastScrollY =
                            (event.getY(0) + event.getY(1)) / 2f;
                    }
                    return true;
                }

                if (action == MotionEvent.ACTION_MOVE) {

                    if (scrolling && event.getPointerCount() >= 2) {
                        float currentY =
                            (event.getY(0) + event.getY(1)) / 2f;

                        float delta = currentY - lastScrollY;

                        if (Math.abs(delta) > 2) {
                            int wheel = (int)(-delta * 4);
                            send("W|" + wheel);
                            lastScrollY = currentY;
                        }

                        return true;
                    }

                    if (event.getPointerCount() == 1) {
                        int pointerIndex =
                            event.findPointerIndex(activePointerId);

                        if (pointerIndex < 0) {
                            return true;
                        }

                        float x = event.getX(pointerIndex);
                        float y = event.getY(pointerIndex);

                        float dx = x - lastX;
                        float dy = y - lastY;

                        if (!dragging &&
                            (Math.abs(dx) > 8 || Math.abs(dy) > 8)) {

                            dragging = true;
                            cancelPendingClick();
                            send("DOWN");
                        }

                        if (dragging) {
                            send("M|" + (int)(dx * 1.5f) +
                                "|" + (int)(dy * 1.5f));
                        } else {
                            if (Math.abs(dx) > 8 || Math.abs(dy) > 8) {
                                lastX = x;
                                lastY = y;
                            }
                        }

                        lastX = x;
                        lastY = y;
                    }

                    return true;
                }

                if (action == MotionEvent.ACTION_POINTER_UP) {
                    if (scrolling) {
                        scrolling = false;

                        int remaining = index == 0 ? 1 : 0;

                        if (remaining < event.getPointerCount()) {
                            activePointerId =
                                event.getPointerId(remaining);

                            lastX = event.getX(remaining);
                            lastY = event.getY(remaining);
                        }
                    }
                    return true;
                }

                if (action == MotionEvent.ACTION_UP) {
                    if (dragging) {
                        releaseDrag();
                    } else if (!scrolling) {
                        handleTap();
                    }

                    activePointerId = -1;
                    scrolling = false;
                    return true;
                }

                if (action == MotionEvent.ACTION_CANCEL) {
                    releaseDrag();
                    scrolling = false;
                    activePointerId = -1;
                    return true;
                }

                return true;
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        cancelPendingClick();

        try {
            if (usbServer != null) {
                usbServer.close();
            }
        } catch (Exception e) {
        }

        try {
            if (bluetoothServer != null) {
                bluetoothServer.close();
            }
        } catch (Exception e) {
        }
    }
}
