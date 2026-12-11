package com.example.tunnelclientsmoke;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

public final class MainActivity extends Activity {
    private static final String TAG = "TunnelClientSmoke";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.i(TAG, "SMOKE_ACTIVITY_STARTED");
        TextView status = new TextView(this);
        status.setPadding(32, 32, 32, 32);
        status.setText("Checking bundled tunnel-client...");
        setContentView(status);

        new Thread(() -> {
            String result;
            try {
                File executable = new File(
                    getApplicationInfo().nativeLibraryDir,
                    "libtunnel_client.so"
                );
                Log.i(TAG, "BINARY path=" + executable.getAbsolutePath()
                    + " exists=" + executable.isFile()
                    + " executable=" + executable.canExecute()
                    + " bytes=" + executable.length());
                if (!executable.isFile() || !executable.canExecute()) {
                    throw new IllegalStateException(
                        "Native executable missing or not executable: " + executable
                    );
                }

                Process process = new ProcessBuilder(
                    executable.getAbsolutePath(),
                    "--version"
                ).redirectErrorStream(true).start();
                Log.i(TAG, "CHILD_PROCESS_STARTED");

                if (!process.waitFor(30, TimeUnit.SECONDS)) {
                    process.destroy();
                    if (!process.waitFor(2, TimeUnit.SECONDS)) {
                        process.destroyForcibly();
                    }
                    throw new IllegalStateException(
                        "tunnel-client --version did not exit within 30 seconds"
                    );
                }

                StringBuilder output = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8)
                )) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        output.append(line).append('\n');
                    }
                }

                int exitCode = process.exitValue();
                Log.i(TAG, "CHILD_PROCESS_EXITED exit=" + exitCode);
                if (exitCode != 0 || output.length() == 0) {
                    throw new IllegalStateException(
                        "tunnel-client exited " + exitCode + ": " + output
                    );
                }

                result = "EXECUTION_OK: " + output.toString().trim();
                Log.i(TAG, result);
            } catch (Exception exception) {
                result = "EXECUTION_FAILED: " + Log.getStackTraceString(exception);
                Log.e(TAG, result);
            }

            final String display = result;
            runOnUiThread(() -> status.setText(display));
        }).start();
    }
}
