package dev.huecoder.md3agent;

import android.app.*;
import android.content.Intent;
import android.os.*;

public final class LoginWait extends Service {
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent i,int flags,int id){
        NotificationManager manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("login","Вход",NotificationManager.IMPORTANCE_LOW));
        PendingIntent back=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
        startForeground(1,new Notification.Builder(this,"login")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("MD3 · Ожидание входа в ChatGPT")
            .setContentText("После подтверждения вернитесь в приложение")
            .setContentIntent(back).build());
        new Handler(getMainLooper()).postDelayed(()->stopSelf(id),150000);
        return START_NOT_STICKY;
    }
    @Override public void onTimeout(int id){stopSelf(id);}
}
