package cn.tracemap;

import androidx.activity.ComponentActivity;
import android.os.Bundle;


public class Main extends ComponentActivity {
    static { System.loadLibrary("traceprobe"); }
    static native String tcp443(String ip, int ttl,int generation);
    static native String udpHop(String ip, int ttl,int generation);
    static native void setGeneration(int id);
    @Override protected void onResume(){super.onResume(); ((TraceAppState)getApplication()).dashboard.resumeNotifications();}
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ((TraceAppState)getApplication()).dashboard.attach(this);
    }
}
