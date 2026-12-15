package com.gustava.lumen;

import android.bluetooth.*;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import java.util.UUID;

/** Exactly one active GATT transaction. No guessed writes; no persistent connections. */
final class BleSession {
    interface Result { void finish(boolean ok, String message); }
    private final Context context;
    private final BluetoothAdapter adapter;
    private final Handler ui;
    private BluetoothGatt active;
    private Result done;
    private Runnable timeout;
    private int generation;
    private static final UUID LUXNET_SERVICE=UUID.fromString("00001700-6c77-2d74-656e-2d74756f6373");
    private static final UUID LUXNET_READ=UUID.fromString("00001702-6c77-2d74-656e-2d74756f6373");
    BleSession(Context c,BluetoothAdapter a,Handler h) { context=c; adapter=a; ui=h; }
    boolean busy() { return done!=null; }
    void cancel() { if (busy()) finish(false,"Отменено"); }
    private void finish(boolean ok,String message) {
        generation++;
        if(timeout!=null) ui.removeCallbacks(timeout);
        timeout=null;
        BluetoothGatt old=active; active=null;
        Result callback=done; done=null;
        if(old!=null) { try {old.disconnect();} catch(Exception ignored){} try {old.close();} catch(Exception ignored){} }
        if(callback!=null) callback.finish(ok,message);
    }
    void run(String address, DriverProfile profile, Boolean power, Result callback) {
        run(address,profile,power,false,callback);
    }
    void listen(String address,Result callback){run(address,null,null,true,callback);}
    private void run(String address, DriverProfile profile, Boolean power, boolean listen, Result callback) {
        if(busy()) { callback.finish(false,"Bluetooth занят"); return; }
        if(adapter==null) {callback.finish(false,"Bluetooth недоступен");return;}
        done=callback; final int token=++generation;
        final boolean diagnostic=profile==null;
        timeout=()->{if(token==generation)finish(false,"Тайм-аут Bluetooth");};
        ui.postDelayed(timeout,12000);
        try {
            BluetoothDevice device=adapter.getRemoteDevice(address);
            active=device.connectGatt(context,false,new BluetoothGattCallback() {
                private String discoveredReport;
                private boolean readingLuxnet;
                private boolean subscribing, listening;
                private final StringBuilder notifications=new StringBuilder();
                private int packets;
                private long listenStart;
                private void finishListen(boolean ok,String why){
                    listening=false;subscribing=false;
                    finish(ok,discoveredReport+"Luxnet 1702 NOTIFY: "+why+"\nPackets: "+packets+"\n"+notifications);
                }
                private void subscribe(BluetoothGatt g,BluetoothGattCharacteristic ch){
                    BluetoothGattDescriptor d=ch.getDescriptor(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"));
                    if((ch.getProperties()&BluetoothGattCharacteristic.PROPERTY_NOTIFY)==0||d==null){finishListen(false,"NOTIFY / CCCD unavailable");return;}
                    try {
                        subscribing=true;
                        if(timeout!=null)ui.removeCallbacks(timeout);
                        timeout=()->{if(valid(g)&&subscribing)finishListen(false,"CCCD timeout");};
                        ui.postDelayed(timeout,5000);
                        if(!g.setCharacteristicNotification(ch,true)){finishListen(false,"Local subscription rejected");return;}
                        boolean queued;
                        if(Build.VERSION.SDK_INT>=33)queued=g.writeDescriptor(d,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)==BluetoothStatusCodes.SUCCESS;
                        else {d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);queued=g.writeDescriptor(d);}
                        if(!queued)finishListen(false,"CCCD write rejected");
                    }catch(Exception e){finishListen(false,"Subscription error: "+e);}
                }
                @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int status){
                    ui.post(()->{if(!valid(g)||!subscribing||!LUXNET_READ.equals(d.getCharacteristic().getUuid())||!UUID.fromString("00002902-0000-1000-8000-00805f9b34fb").equals(d.getUuid()))return;
                        subscribing=false;
                        if(status!=BluetoothGatt.GATT_SUCCESS){finishListen(false,"CCCD status "+status);return;}
                        listening=true;listenStart=SystemClock.elapsedRealtime();
                        if(timeout!=null)ui.removeCallbacks(timeout);
                        timeout=()->{if(valid(g)&&listening)finishListen(true,"30-second capture complete");};
                        ui.postDelayed(timeout,30000);
                    });
                }
                private void recordNotify(BluetoothGatt g,BluetoothGattCharacteristic ch,byte[] value){
                    if(!valid(g)||!listening||!LUXNET_READ.equals(ch.getUuid()))return;
                    packets++;
                    if(packets<=200)notifications.append(SystemClock.elapsedRealtime()-listenStart).append(" ms: ").append(DriverProfile.hex(value)).append('\n');
                    if(packets==200)finishListen(true,"200-packet capture limit");
                }
                @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic ch){
                    byte[] value=ch.getValue();final byte[] copy=value==null?null:value.clone();
                    ui.post(()->recordNotify(g,ch,copy));
                }
                @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic ch,byte[] value){
                    final byte[] copy=value==null?null:value.clone();
                    ui.post(()->recordNotify(g,ch,copy));
                }
                private void finishRead(BluetoothGatt g,BluetoothGattCharacteristic ch,int status,byte[] value){
                    if(!valid(g)||!diagnostic||!readingLuxnet||!LUXNET_READ.equals(ch.getUuid()))return;
                    readingLuxnet=false;
                    String suffix=status==BluetoothGatt.GATT_SUCCESS
                        ?"Luxnet 1702 READ ("+(value==null?0:value.length)+" bytes): "+DriverProfile.hex(value)
                        :"Luxnet 1702 READ error: "+status;
                    finish(true,discoveredReport+suffix+"\n");
                }
                @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic ch,int status){
                    byte[] value=ch.getValue();final byte[] copy=value==null?null:value.clone();
                    ui.post(()->finishRead(g,ch,status,copy));
                }
                @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic ch,byte[] value,int status){
                    final byte[] copy=value==null?null:value.clone();
                    ui.post(()->finishRead(g,ch,status,copy));
                }
                private boolean valid(BluetoothGatt g) { return token==generation && active==g && done!=null; }
                @Override public void onConnectionStateChange(BluetoothGatt g,int status,int state) {
                    ui.post(()->{if(!valid(g))return;
                        if(status!=BluetoothGatt.GATT_SUCCESS) {if(listening||subscribing)finishListen(false,"GATT status "+status);else finish(false,"Ошибка подключения GATT: "+status);return;}
                        if(state==BluetoothProfile.STATE_CONNECTED) {try {if(!g.discoverServices())finish(false,"Не удалось начать поиск GATT");}catch(Exception e){finish(false,e.toString());}}
                        else if(state==BluetoothProfile.STATE_DISCONNECTED){if(listening||subscribing)finishListen(false,"Disconnected");else finish(false,"Соединение разорвано");}
                    });
                }
                @Override public void onServicesDiscovered(BluetoothGatt g,int status) {
                    ui.post(()->{if(!valid(g))return;
                        if(status!=BluetoothGatt.GATT_SUCCESS) {finish(false,"Ошибка обнаружения GATT: "+status);return;}
                        if(diagnostic) {
                            StringBuilder s=new StringBuilder("GATT services: "+g.getServices().size()+"\n");
                            for(BluetoothGattService svc:g.getServices()) {
                                s.append("Service ").append(svc.getUuid()).append('\n');
                                for(BluetoothGattCharacteristic ch:svc.getCharacteristics()) {
                                    int p=ch.getProperties();s.append("  Characteristic ").append(ch.getUuid()).append(" properties=0x").append(Integer.toHexString(p));
                                    if((p&2)!=0)s.append(" READ");if((p&4)!=0)s.append(" WRITE_NO_RESPONSE");if((p&8)!=0)s.append(" WRITE");if((p&16)!=0)s.append(" NOTIFY");if((p&32)!=0)s.append(" INDICATE");s.append('\n');
                                    for(BluetoothGattDescriptor d:ch.getDescriptors())s.append("    Descriptor ").append(d.getUuid()).append('\n');
                                }
                            }
                            discoveredReport=s.toString();
                            BluetoothGattService svc=g.getService(LUXNET_SERVICE);
                            BluetoothGattCharacteristic ch=svc==null?null:svc.getCharacteristic(LUXNET_READ);
                            if(listen){if(ch==null)finishListen(false,"Characteristic unavailable");else subscribe(g,ch);return;}
                            if(ch==null||(ch.getProperties()&BluetoothGattCharacteristic.PROPERTY_READ)==0){
                                finish(true,discoveredReport+"Luxnet 1702 READ: unavailable\n");return;
                            }
                            try{
                                readingLuxnet=true;
                                if(timeout!=null)ui.removeCallbacks(timeout);
                                timeout=()->{if(valid(g)&&readingLuxnet){readingLuxnet=false;finish(true,discoveredReport+"Luxnet 1702 READ: timeout\n");}};
                                ui.postDelayed(timeout,4000);
                                if(!g.readCharacteristic(ch)){readingLuxnet=false;finish(true,discoveredReport+"Luxnet 1702 READ: could not start\n");}
                            }catch(Exception e){readingLuxnet=false;finish(true,discoveredReport+"Luxnet 1702 READ error: "+e.getMessage()+"\n");}
                            return;
                        }
                        try {
                            BluetoothGattService svc=g.getService(profile.service);
                            BluetoothGattCharacteristic ch=svc==null?null:svc.getCharacteristic(profile.characteristic);
                            if(ch==null){finish(false,"Профиль не совпадает с UUID устройства");return;}
                            int p=ch.getProperties(); boolean ack=(p&BluetoothGattCharacteristic.PROPERTY_WRITE)!=0;
                            if(!ack && (p&BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)==0){finish(false,"Характеристика не поддерживает запись");return;}
                            byte[] data=profile.command(Boolean.TRUE.equals(power));
                            int type=ack?BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT:BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
                            boolean queued;
                            ch.setWriteType(type);
                            if(Build.VERSION.SDK_INT>=33) queued=g.writeCharacteristic(ch,data,type)==BluetoothStatusCodes.SUCCESS;
                            else {ch.setValue(data);queued=g.writeCharacteristic(ch);}
                            if(!queued)finish(false,"Не удалось отправить команду");
                        }catch(Exception e){finish(false,e.toString());}
                    });
                }
                @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic ch,int status) {
                    ui.post(()->{if(!valid(g)||diagnostic||!ch.getUuid().equals(profile.characteristic))return;
                        if(status==BluetoothGatt.GATT_SUCCESS) finish(true,ch.getWriteType()==BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE?"Передано без ответа лампы":"Запись GATT подтверждена; состояние света не проверено");
                        else finish(false,"Ошибка записи GATT: "+status);
                    });
                }
            },BluetoothDevice.TRANSPORT_LE);
            if(active==null)finish(false,"Не удалось открыть GATT");
        }catch(Exception e){finish(false,e.toString());}
    }
}
