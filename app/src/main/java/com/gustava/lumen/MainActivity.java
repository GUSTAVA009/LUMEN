package com.gustava.lumen;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

public final class MainActivity extends Activity {
    private static final int BG=0xff101722,PANEL=0xff1d2836,SOFT=0xff283749,TEXT=0xfff0f3f6,MUTED=0xffafbfcd,ACCENT=0xfff9cf82;
    private static final String NONE="Без секции";
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final LinkedHashMap<String,Lamp> lamps=new LinkedHashMap<>();
    private final LinkedHashMap<String,Found> found=new LinkedHashMap<>();
    private final Map<String,String> results=new HashMap<>();
    private final ArrayDeque<Lamp> queue=new ArrayDeque<>();
    private final TreeSet<String> sections=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    private final Runnable scanEnd=()->stopScan(true);
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private BleSession ble;
    private SharedPreferences prefs;
    private LinearLayout root, body;
    private ScrollView scroll;
    private TextView status;
    private String screen="catalog", sectionFilter=null, report="", testAddress=null;
    private String message="Готово к поиску";
    private DriverProfile profile;
    private boolean verified=false, scanning=false, allNames=false, running=false, batchPower=false, destroying=false;
    private int testBits=0, batchTotal=0, batchOk=0, batchFailed=0, batchGeneration=0;
    private int pendingEnable=0;
    private long lastRender=0;
    private boolean bulkDiagnosing=false;
    private int bulkGeneration=0, bulkTotal=0, bulkDone=0, bulkOk=0;
    private final ArrayDeque<String> bulkQueue=new ArrayDeque<>();
    private final LinkedHashMap<String,String> bulkInfo=new LinkedHashMap<>();
    private final StringBuilder bulkLog=new StringBuilder();
    private String bulkReport="", inventoryReport="", pendingExport="";

    private static final class Found {
        final String address; String name, packet, advertisedServices; int rssi; boolean connectable, frameHint; long seenAt; LuxnetDiscovery.Role role=LuxnetDiscovery.Role.UNKNOWN;
        final LuxnetFrame.Observation observation=new LuxnetFrame.Observation();
        Found(String a){address=a;}
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs=getSharedPreferences("lumen_local",MODE_PRIVATE);
        BluetoothManager manager=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);
        adapter=manager==null?null:manager.getAdapter(); ble=new BleSession(this,adapter,ui);
        load();
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(BG);
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(dp(16)+i.getSystemWindowInsetLeft(),dp(10)+i.getSystemWindowInsetTop(),dp(16)+i.getSystemWindowInsetRight(),dp(10)+i.getSystemWindowInsetBottom());return i.consumeSystemWindowInsets();});
        root.setPadding(dp(16),dp(10),dp(16),dp(10));
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        setContentView(root);root.requestApplyInsets();
        TextView title=label("LUMEN",28,TEXT,true);root.addView(title);
        TextView sub=label("Локальное управление освещением",14,MUTED,false);root.addView(sub);
        status=label(message,14,ACCENT,false); LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.topMargin=dp(12);sp.bottomMargin=dp(10);root.addView(status,sp);
        LinearLayout nav=row();nav.addView(button("Лампы",()->navigate("catalog"),false),weight());nav.addView(button("Поиск",()->navigate("scan"),false),weight());nav.addView(button("Драйвер",()->navigate("driver"),false),weight());root.addView(nav);
        scroll=new ScrollView(this);scroll.setFillViewport(true);body=column();body.setPadding(0,dp(8),0,dp(12));scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        render(false);
    }
    private int dp(float d){return (int)(getResources().getDisplayMetrics().density*d+0.5f);}
    private LinearLayout column(){LinearLayout x=new LinearLayout(this);x.setOrientation(LinearLayout.VERTICAL);return x;}
    private LinearLayout row(){LinearLayout x=new LinearLayout(this);x.setOrientation(LinearLayout.HORIZONTAL);x.setGravity(Gravity.CENTER_VERTICAL);return x;}
    private LinearLayout.LayoutParams weight(){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.setMargins(dp(2),dp(2),dp(2),dp(2));return p;}
    private GradientDrawable rounded(int c,int r){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(r));return d;}
    private TextView label(String t,int size,int color,boolean bold){TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
    private Button button(String text,Runnable action,boolean primary){Button b=new Button(this);b.setText(text);b.setTextSize(13);b.setAllCaps(false);b.setTextColor(primary?BG:TEXT);b.setBackground(rounded(primary?ACCENT:SOFT,12));b.setPadding(dp(9),dp(8),dp(9),dp(8));b.setMinHeight(dp(44));b.setMinimumHeight(dp(44));b.setOnClickListener(v->action.run());return b;}
    private void addButton(LinearLayout parent,String name,Runnable r,boolean primary){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(8);parent.addView(button(name,r,primary),lp);}
    private void pair(LinearLayout parent,String a,Runnable ra,String b,Runnable rb,boolean enabled){LinearLayout x=row();Button one=button(a,ra,true),two=button(b,rb,false);one.setEnabled(enabled);two.setEnabled(enabled);if(!enabled){one.setAlpha(.45f);two.setAlpha(.45f);}x.addView(one,weight());x.addView(two,weight());parent.addView(x);}
    private LinearLayout card(){LinearLayout c=column();c.setBackground(rounded(PANEL,18));c.setPadding(dp(14),dp(13),dp(14),dp(13));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,dp(5),0,dp(8));body.addView(c,p);return c;}
    private void note(LinearLayout parent,String t){TextView n=label(t,14,MUTED,false);n.setPadding(0,dp(4),0,dp(5));parent.addView(n);}
    private void heading(LinearLayout p,String t){p.addView(label(t,18,TEXT,true));}
    private void setStatus(String s){message=s;if(status!=null)status.setText(s);}
    private void navigate(String next){screen=next;render(false);}
    private void render(boolean keep){if(body==null||destroying)return;int pos=keep?scroll.getScrollY():0;body.removeAllViews();if(screen.equals("catalog"))catalog();else if(screen.equals("scan"))scanScreen();else driverScreen();scroll.post(()->scroll.scrollTo(0,pos));}
    private void refreshCatalog(){if(screen.equals("catalog"))render(true);}
    private void load(){
        sections.add(NONE);
        report=prefs.getString("last_diagnostic","");
        bulkReport=prefs.getString("bulk_diagnostic","");
        inventoryReport=prefs.getString("ble_inventory","");
        try {JSONArray a=new JSONArray(prefs.getString("sections","[]"));for(int i=0;i<a.length();i++){String s=a.getString(i).trim();if(!s.isEmpty())sections.add(s);}}catch(Exception ignored){}
        try {JSONArray a=new JSONArray(prefs.getString("lamps","[]"));for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);String addr=o.getString("address");if(!BluetoothAdapter.checkBluetoothAddress(addr))continue;Lamp l=new Lamp(addr,o.getString("label"),o.optString("section",NONE));l.role=o.optString("role","SENSOR");lamps.put(l.address,l);sections.add(l.section);}}catch(Exception ignored){}
        try {JSONObject o=new JSONObject(prefs.getString("driver",""));profile=new DriverProfile(o.getString("service"),o.getString("characteristic"),o.getString("on"),o.getString("off"));verified=o.optBoolean("verified",false);}catch(Exception ignored){profile=null;verified=false;}
    }
    private void save(){try {JSONArray a=new JSONArray();for(Lamp l:lamps.values()){JSONObject o=new JSONObject();o.put("address",l.address);o.put("label",l.label);o.put("section",l.section);o.put("role",l.role);a.put(o);}prefs.edit().putString("lamps",a.toString()).putString("sections",new JSONArray(sections).toString()).apply();}catch(Exception e){setStatus("Ошибка сохранения каталога");}}
    private void saveProfile(){if(profile==null){prefs.edit().remove("driver").apply();return;}try{JSONObject o=new JSONObject();o.put("service",profile.service.toString());o.put("characteristic",profile.characteristic.toString());o.put("on",DriverProfile.hex(profile.command(true)));o.put("off",DriverProfile.hex(profile.command(false)));o.put("verified",verified);prefs.edit().putString("driver",o.toString()).apply();}catch(Exception e){setStatus("Ошибка сохранения профиля");}}
    private void catalog(){
        LinearLayout overview=card();heading(overview,"Контроллеры · "+controlLamps(null).size());note(overview,"Ранее сохранённые датчики и неопределённые устройства: "+(lamps.size()-controlLamps(null).size())+". Они остаются в каталоге, но команды на них не отправляются.");note(overview,"Секции: "+(sections.size()-1)+"  •  Драйвер: "+(verified?"проверен оператором":profile==null?"не определён":"ожидает проверки"));
        if(!verified)note(overview,"Общее и секционное управление заблокировано до проверки команд на одной лампе.");
        pair(overview,"Включить все",()->confirmBatch(null,true),"Выключить все",()->confirmBatch(null,false),verified&&!running&&!bulkDiagnosing&&!ble.busy()&&!controlLamps(null).isEmpty());
        if(running){note(overview,"Очередь: "+(batchOk+batchFailed)+" / "+batchTotal+" · передано "+batchOk+" · ошибок "+batchFailed);addButton(overview,"Остановить очередь",this::cancelBatch,false);}
        addButton(overview,"+ Создать секцию",this::createSection,false);
        addButton(overview,"Распределить лампы по секциям",this::bulkAssign,false);
        addButton(overview,"Показать: "+(sectionFilter==null?"все секции":sectionFilter),this::chooseFilter,false);
        for(String section:sections){if(sectionFilter!=null&&!section.equals(sectionFilter))continue;List<Lamp> members=Lamp.select(lamps.values(),section);LinearLayout c=card();heading(c,section+"  ·  "+members.size());pair(c,"Включить секцию",()->confirmBatch(section,true),"Выключить секцию",()->confirmBatch(section,false),verified&&!running&&!bulkDiagnosing&&!ble.busy()&&!controlLamps(section).isEmpty());
            for(Lamp l:members){View line=new View(this);line.setBackgroundColor(SOFT);LinearLayout.LayoutParams divider=new LinearLayout.LayoutParams(-1,dp(1));divider.topMargin=dp(9);divider.bottomMargin=dp(9);c.addView(line,divider);LinearLayout top=row();LinearLayout info=column();info.addView(label(l.label,16,TEXT,true));note(info,roleLabel(l.role));note(info,l.address+" · "+results.getOrDefault(l.address,"Состояние не считано"));top.addView(info,new LinearLayout.LayoutParams(0,-2,1));top.addView(button("•••",()->editLamp(l),false),new LinearLayout.LayoutParams(dp(54),-2));c.addView(top);
                pair(c,"Включить",()->individual(l,true),"Выключить",()->individual(l,false),profile!=null&&canControl(l)&&!running&&!bulkDiagnosing&&!ble.busy());
            }
        }
        if(lamps.isEmpty()){LinearLayout c=card();note(c,"В каталоге пока нет ламп. Включите светильники и выполните поиск.");addButton(c,"Найти светильники",()->navigate("scan"),true);}
    }
    private String nextLabel(){int n=1;HashSet<String> names=new HashSet<>();for(Lamp l:lamps.values())names.add(l.label);while(names.contains(String.format(Locale.ROOT,"Лампа %03d",n)))n++;return String.format(Locale.ROOT,"Лампа %03d",n);}
    private EditText field(LinearLayout parent,String hint,String value){EditText e=new EditText(this);e.setSingleLine(true);e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);e.setTextColor(TEXT);e.setHintTextColor(MUTED);e.setHint(hint);e.setText(value);parent.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
    private LinearLayout dialogBody(){LinearLayout c=column();c.setPadding(dp(20),dp(8),dp(20),dp(8));return c;}
    private String canonicalSection(String s){String t=s.trim();if(t.isEmpty())return NONE;for(String item:sections)if(item.equalsIgnoreCase(t))return item;sections.add(t);return t;}
    private void createSection(){LinearLayout c=dialogBody();EditText input=field(c,"Название секции","");new AlertDialog.Builder(this).setTitle("Новая секция").setView(c).setNegativeButton("Отмена",null).setPositiveButton("Создать",(d,w)->{if(!input.getText().toString().trim().isEmpty()){canonicalSection(input.getText().toString());save();refreshCatalog();}}).show();}
    private void chooseFilter(){ArrayList<String> opts=new ArrayList<>();opts.add("Все секции");opts.addAll(sections);new AlertDialog.Builder(this).setTitle("Фильтр").setItems(opts.toArray(new String[0]),(d,w)->{sectionFilter=w==0?null:opts.get(w);render(false);}).show();}
    private void bulkAssign(){if(lamps.isEmpty()){setStatus("Сначала добавьте лампы");return;}ArrayList<Lamp> list=new ArrayList<>(lamps.values());String[] names=new String[list.size()];boolean[] checked=new boolean[list.size()];for(int i=0;i<list.size();i++)names[i]=list.get(i).label+" · "+list.get(i).section;new AlertDialog.Builder(this).setTitle("Выберите светильники").setMultiChoiceItems(names,checked,(d,w,b)->checked[w]=b).setNegativeButton("Отмена",null).setPositiveButton("Назначить секцию",(d,w)->{ArrayList<Lamp> selected=new ArrayList<>();for(int i=0;i<checked.length;i++)if(checked[i])selected.add(list.get(i));if(selected.isEmpty())return;String[] opts=sections.toArray(new String[0]);new AlertDialog.Builder(this).setTitle("Секция для "+selected.size()+" ламп").setItems(opts,(dd,ww)->{for(Lamp l:selected)l.section=opts[ww];save();refreshCatalog();}).show();}).show();}
    private void editLamp(Lamp l){LinearLayout c=dialogBody();EditText name=field(c,"Имя",l.label);EditText sec=field(c,"Секция",l.section);AlertDialog editor=new AlertDialog.Builder(this).setTitle("Светильник").setView(c).setNegativeButton("Отмена",null).setNeutralButton("Диагностика",(d,w)->probe(l.address)).setPositiveButton("Сохранить",(d,w)->{String n=name.getText().toString().trim();if(!n.isEmpty())l.label=n;l.section=canonicalSection(sec.getText().toString());save();refreshCatalog();}).show();addButton(c,"Удалить из каталога",()->{if(running||bulkDiagnosing||ble.busy()){setStatus("Остановите очередь перед удалением");return;}new AlertDialog.Builder(this).setTitle("Удалить "+l.label+"?").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{lamps.remove(l.address);results.remove(l.address);save();editor.dismiss();refreshCatalog();}).show();},false);}
    private boolean hasPermissions(){if(Build.VERSION.SDK_INT>=31)return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED&&checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
    private boolean ready(boolean scanAction){if(adapter==null){setStatus("Bluetooth недоступен");return false;}if(!hasPermissions()){requestPermissions(Build.VERSION.SDK_INT>=31?new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT}:new String[]{Manifest.permission.ACCESS_FINE_LOCATION},scanAction?101:102);return false;}try{if(!adapter.isEnabled()){pendingEnable=scanAction?1:0;startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),201);return false;}}catch(Exception e){setStatus(e.toString());return false;}return true;}
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] grants){super.onRequestPermissionsResult(req,p,grants);if(hasPermissions()){if(req==101)startScan();else setStatus("Разрешение получено. Повторите действие.");}else setStatus("Для Bluetooth нужен доступ к ближайшим устройствам (Android 6–11: геопозиция).");}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==202){
        String value=pendingExport;pendingExport="";
        if(result==RESULT_OK&&data!=null&&data.getData()!=null&&!value.isEmpty()){
            try(java.io.OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
                if(out==null)throw new java.io.IOException("No stream");
                out.write(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));setStatus("Отчёт .txt сохранён");
            }catch(Exception e){setStatus("Не удалось сохранить отчёт: "+e.getMessage());}
        }
        return;
        }if(request==201){int was=pendingEnable;pendingEnable=0;if(result==RESULT_OK&&was==1)startScan();else setStatus(result==RESULT_OK?"Bluetooth включён. Повторите действие.":"Bluetooth выключен");}}
    private final ScanCallback scanCallback=new ScanCallback(){
        @Override public void onScanResult(int type,ScanResult r){ui.post(()->ingest(r));}
        @Override public void onBatchScanResults(List<ScanResult> list){ui.post(()->{for(ScanResult r:list)ingest(r);});}
        @Override public void onScanFailed(int code){ui.post(()->{stopScan(false);setStatus("Ошибка BLE-сканирования: "+code);if(screen.equals("scan"))render(true);});}
    };
    private void ingest(ScanResult r){if(!scanning||destroying)return;try{String a=r.getDevice().getAddress();ScanRecord record=r.getScanRecord();String name=record==null?null:record.getDeviceName();if(name==null)name=r.getDevice().getName();Found f=found.get(a);if(f==null){f=new Found(a);found.put(a,f);}if(name!=null&&!name.isEmpty())f.name=name;f.role=LuxnetDiscovery.classify(f.name);f.seenAt=SystemClock.elapsedRealtime();
        Lamp known=lamps.get(a);if(known!=null&&f.role!=LuxnetDiscovery.Role.UNKNOWN&&!known.role.equals(f.role.name())){known.role=f.role.name();save();}
        f.rssi=r.getRssi();f.connectable=Build.VERSION.SDK_INT<26||r.isConnectable();if(record!=null){f.packet=DriverProfile.hex(record.getBytes());f.advertisedServices=String.valueOf(record.getServiceUuids());byte[] payload=record.getManufacturerSpecificData(0x0059);f.frameHint=LuxnetDiscovery.observedFrame(payload);if(f.frameHint)f.observation.add(LuxnetFrame.decode(payload),f.seenAt);}long now=SystemClock.elapsedRealtime();if(now-lastRender>900){lastRender=now;setStatus("Поиск · контроллеры: "+candidates().size()+" · датчики: "+sensorCount());if(screen.equals("scan"))render(true);}}catch(Exception e){setStatus("Ошибка чтения рекламы BLE");}}
    private List<Found> candidates(){ArrayList<Found> list=new ArrayList<>();for(Found f:found.values())if(LuxnetDiscovery.controller(f.role))list.add(f);return list;}
    private int sensorCount(){int n=0;for(Found f:found.values())if(f.role==LuxnetDiscovery.Role.SENSOR)n++;return n;}
    private String roleLabel(String role){try{return LuxnetDiscovery.label(LuxnetDiscovery.Role.valueOf(role));}catch(Exception e){return LuxnetDiscovery.label(LuxnetDiscovery.Role.UNKNOWN);}}
    private boolean canControl(Lamp l){return "CONTROLLER".equals(l.role);}
    private List<Lamp> controlLamps(String section){List<Lamp> list=Lamp.select(lamps.values(),section);list.removeIf(l->!canControl(l));return list;}
    private void startScan(){if(scanning)return;if(running||bulkDiagnosing||ble.busy()){setStatus("Сначала завершите очередь или диагностику");return;}if(!ready(true))return;try{scanner=adapter.getBluetoothLeScanner();if(scanner==null){setStatus("BLE-сканер недоступен");return;}// Preserve named Luxnet observations across scans, remove unrelated stale results.
        Iterator<Found> old=found.values().iterator();while(old.hasNext()){Found f=old.next();if(f.role==LuxnetDiscovery.Role.UNKNOWN&&!f.frameHint)old.remove();}
        scanning=true;scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),scanCallback);ui.postDelayed(scanEnd,120000);setStatus("Поиск контроллеров · 120 секунд");if(screen.equals("scan"))render(true);}catch(Exception e){scanning=false;setStatus("Не удалось начать поиск: "+e.getMessage());}}
    private void stopScan(boolean redraw){ui.removeCallbacks(scanEnd);if(scanning){scanning=false;try{if(scanner!=null)scanner.stopScan(scanCallback);}catch(Exception ignored){}setStatus("Поиск завершён · контроллеры: "+candidates().size()+" · датчики: "+sensorCount()+" · BLE: "+found.size());}if(redraw&&screen.equals("scan"))render(true);}
    private void scanScreen(){
        LinearLayout c=card();heading(c,"Поиск контроллеров Luxnet");
        note(c,"Контроллеры: "+candidates().size()+"  •  Датчики: "+sensorCount()+"  •  BLE: "+found.size());
        note(c,"Ищем LightMesh, LightMini220, LuxnetMini220 и Light, включая сокращённые имена. LightSen не добавляется как лампа. Имена — только признаки; протокол команд не подтверждён.");
        note(c,"Если постоянная трансляция ID выключена, контроллер может быть виден лишь первую минуту после штатного включения питания. Приложение не меняет эти настройки.");
        addButton(c,scanning?"Остановить поиск":"Начать поиск контроллеров (120 с)",()->{if(scanning)stopScan(true);else startScan();},true);
        addButton(c,"Добавить найденные контроллеры",this::addAll,false);
        addButton(c,"Прочитать данные ближайшего LightSen",this::readNearestSensor,false);addButton(c,"Прослушать ближайший LightSen (30 с)",this::listenNearestSensor,false);
        diagnosticButtons(c);
        addButton(c,allNames?"Показать только кандидатов Luxnet":"Показать все BLE (диагностика)",()->{allNames=!allNames;render(true);},false);
        if(candidates().isEmpty())note(c,"Контроллеры пока не обнаружены. Это не означает, что их нет в mesh-сети.");
        List<Found> list=new ArrayList<>(found.values());
        list.sort(Comparator.comparingInt((Found f)->LuxnetDiscovery.controller(f.role)?0:f.role==LuxnetDiscovery.Role.SENSOR?2:1).thenComparing(Comparator.comparingInt((Found f)->f.rssi).reversed()));
        for(Found f:list){
            boolean controller=LuxnetDiscovery.controller(f.role);
            if(!allNames&&f.role==LuxnetDiscovery.Role.UNKNOWN&&!f.frameHint)continue;
            LinearLayout item=card();heading(item,f.name==null?"Без имени":f.name);
            note(item,f.address+" · "+f.rssi+" dBm · "+(f.connectable?"GATT доступен предположительно":"не подключается по GATT"));
            note(item,LuxnetDiscovery.label(f.role)+(f.frameHint?" · похожая реклама 0059":"")+(SystemClock.elapsedRealtime()-f.seenAt>120000?" · не видели недавно":""));
            if(f.frameHint&&f.observation.latest()!=null)note(item,f.observation.latest().summary()+" · предположительная расшифровка");
            addButton(item,"Считать UUID / реклама BLE",()->probe(f.address),false);
            if(controller&&!lamps.containsKey(f.address))addButton(item,"Добавить контроллер",()->{addFound(f,NONE);save();render(true);},true);
        }
    }
    private void listenNearestSensor(){
        if(running||bulkDiagnosing||ble.busy()){setStatus("Bluetooth занят");return;}
        if(!ready(false))return;
        Found best=null;for(Found f:found.values())if(f.connectable&&f.role==LuxnetDiscovery.Role.SENSOR&&(best==null||f.rssi>best.rssi))best=f;
        if(best==null){setStatus("Сначала выполните поиск LightSen");return;}
        final String address=best.address;
        final String head="LUMEN notification diagnostic\n"+deviceInfo(address);
        stopScan(false);
        setStatus("Подключение и прослушивание LightSen 30 с · "+address);
        ble.listen(address,(ok,msg)->{
            report=head+(ok?"":"GATT error: ")+msg;
            prefs.edit().putString("last_diagnostic",report).apply();
            setStatus(ok?"Прослушивание завершено. Скопируйте отчёт.":"Прослушивание прервано. Проверьте отчёт.");
            if(!destroying){screen="driver";render(false);}
        });
    }
    private void readNearestSensor(){
        if(running||bulkDiagnosing||ble.busy()){setStatus("Bluetooth занят");return;}
        Found best=null;for(Found f:found.values())if(f.connectable&&f.role==LuxnetDiscovery.Role.SENSOR&&(best==null||f.rssi>best.rssi))best=f;
        if(best==null){setStatus("Сначала выполните поиск LightSen");return;}
        probe(best.address);
    }
    private String deviceInfo(String address){
        Found f=found.get(address);Lamp l=lamps.get(address);
        StringBuilder b=new StringBuilder("Address: ").append(address).append('\n');
        if(l!=null)b.append("Catalog: ").append(l.label).append(" / ").append(l.section).append('\n');
        if(f==null)return b.append("Advertisement: not captured in current scan\n").toString();
        b.append("Name: ").append(f.name==null?"(unknown)":f.name).append('\n')
         .append("Role: ").append(f.role.name()).append('\n')
         .append("Observed manufacturer frame: ").append(f.frameHint).append('\n')
         .append("RSSI: ").append(f.rssi).append(" dBm\n")
         .append("Connectable: ").append(f.connectable).append('\n')
         .append("Advertised service UUIDs: ").append(f.advertisedServices==null?"not advertised":f.advertisedServices).append('\n')
         .append("Advertisement: ").append(f.packet==null?"not captured":f.packet).append('\n');
        if(f.frameHint)b.append(f.observation.report());
        return b.toString();
    }
    private void diagnosticButtons(LinearLayout c){
        addButton(c,"Скопировать расшифрованные пакеты Luxnet",this::copyDecoded,false);
        addButton(c,"Скопировать все найденные BLE",this::copyInventory,false);
        addButton(c,bulkDiagnosing?"Остановить диагностику UUID":"Диагностика UUID светильников",()->{if(bulkDiagnosing)finishBulk(true);else chooseBulk();},true);
        if(bulkDiagnosing)note(c,"Диагностика: "+bulkDone+" / "+bulkTotal+" · успешно "+bulkOk+". Не закрывайте приложение.");
        addButton(c,"Скопировать UUID / общий отчёт",()->copyText(bulkReport,"LUMEN UUID"),false);
        if(!bulkReport.isEmpty())addButton(c,"Сохранить полный отчёт .txt",()->exportText(bulkReport),false);
    }
    private void copyDecoded(){
        ArrayList<Found> list=new ArrayList<>(found.values());
        list.removeIf(f->!f.frameHint||f.observation.latest()==null);
        list.sort(Comparator.comparingLong(f->f.observation.latest().candidateId));
        if(list.isEmpty()){setStatus("Нет подходящих пакетов. Выполните поиск.");return;}
        StringBuilder b=new StringBuilder("LUMEN decoded manufacturer advertisements\nHypotheses only; not a verified control protocol.\nFrames: "+list.size()+"\n");
        for(Found f:list){
            b.append("\n---\n").append("Address: ").append(f.address).append("\nName: ").append(f.name).append("\nRSSI: ").append(f.rssi).append(" dBm\n").append(f.observation.report()).append("Advertisement: ").append(f.packet).append('\n');
        }
        copyText(b.toString(),"LUMEN decoded advertisements");
    }
    private void copyInventory(){
        if(!found.isEmpty()){
            ArrayList<Found> list=new ArrayList<>(found.values());
            list.sort(Comparator.comparingInt((Found f)->f.rssi).reversed());
            StringBuilder b=new StringBuilder("LUMEN BLE inventory\nTotal: "+list.size()+"\nController candidates: "+candidates().size()+"\nLightSen sensors: "+sensorCount()+"\n");
            for(Found f:list)b.append("\n---\n").append(deviceInfo(f.address));
            inventoryReport=b.toString();
            prefs.edit().putString("ble_inventory",inventoryReport).apply();
        }
        copyText(inventoryReport,"LUMEN BLE inventory");
    }
    private void copyText(String value,String title){
        if(value==null||value.isEmpty()){setStatus("Отчёта ещё нет. Сначала выполните поиск или диагностику.");return;}
        if(value.length()<=100000){putClipboard(value,title);return;}
        final ArrayList<String> chunks=new ArrayList<>();
        int start=0;
        while(start<value.length()){
            int end=Math.min(start+95000,value.length());
            if(end<value.length()){
                int nl=value.lastIndexOf('\n',end);
                if(nl>start)end=nl+1;
            }
            chunks.add(value.substring(start,end));start=end;
        }
        String[] names=new String[chunks.size()];
        for(int i=0;i<names.length;i++)names[i]="Часть "+(i+1)+" из "+names.length;
        new AlertDialog.Builder(this).setTitle("Большой отчёт: выберите часть для копирования").setItems(names,(d,w)->putClipboard(chunks.get(w),title+" "+names[w])).setNeutralButton("Сохранить весь .txt",(d,w)->exportText(value)).setNegativeButton("Отмена",null).show();
    }
    private void putClipboard(String value,String title){
        try{
            android.content.ClipboardManager cm=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            if(cm==null)throw new IllegalStateException("Clipboard unavailable");
            cm.setPrimaryClip(ClipData.newPlainText(title,value));
            setStatus("Скопировано: "+value.length()+" символов");
            Toast.makeText(this,"Отчёт скопирован",Toast.LENGTH_SHORT).show();
        }catch(Exception e){setStatus("Не удалось скопировать. Сохраните отчёт .txt.");}
    }
    private void exportText(String value){
        if(value==null||value.isEmpty()){setStatus("Отчёта пока нет");return;}
        pendingExport=value;
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain").putExtra(Intent.EXTRA_TITLE,"LUMEN-diagnostic.txt");
        try{startActivityForResult(i,202);}catch(Exception e){pendingExport="";setStatus("Не удалось открыть сохранение файла");}
    }
    private void chooseBulk(){
        if(running||bulkDiagnosing||ble.busy()){setStatus("Bluetooth занят");return;}
        if(!ready(false))return;
        ArrayList<Found> list=new ArrayList<>(found.values());
        list.sort(Comparator.comparingInt((Found f)->f.rssi).reversed());
        final LinkedHashSet<String> nearby=new LinkedHashSet<>();
        for(Found f:list)if(f.connectable&&LuxnetDiscovery.controller(f.role))nearby.add(f.address);
        final ArrayList<String> catalog=new ArrayList<>();for(Lamp l:controlLamps(null))catalog.add(l.address);
        final ArrayList<String> equipment=new ArrayList<>();for(Found f:list)if(f.connectable&&(f.role!=LuxnetDiscovery.Role.UNKNOWN||f.frameHint))equipment.add(f.address);
        new AlertDialog.Builder(this).setTitle("Диагностика UUID без команд управления")
            .setItems(new String[]{"Найденные контроллеры ("+nearby.size()+")","Сохранённые контроллеры ("+catalog.size()+")","Все кандидаты Luxnet (включая датчики) ("+equipment.size()+")"},(d,w)->beginBulk(w==0?nearby:w==1?catalog:equipment))
            .setNegativeButton("Отмена",null).show();
    }
    private void beginBulk(Collection<String> addresses){
        if(addresses.isEmpty()){setStatus("Нет устройств для диагностики. Выполните поиск.");return;}
        if(running||bulkDiagnosing||ble.busy()||!ready(false))return;
        stopScan(false);bulkQueue.clear();bulkInfo.clear();bulkLog.setLength(0);
        for(String a:addresses){if(!bulkInfo.containsKey(a)){bulkQueue.add(a);bulkInfo.put(a,deviceInfo(a));}}
        bulkTotal=bulkQueue.size();bulkDone=0;bulkOk=0;bulkGeneration++;bulkDiagnosing=true;
        updateBulkReport("IN PROGRESS");render(true);nextBulk();
    }
    private void updateBulkReport(String state){
        bulkReport="LUMEN bulk BLE diagnostic\nStatus: "+state+"\nCompleted: "+bulkDone+" / "+bulkTotal+"\nSuccessful: "+bulkOk+"\nFailed: "+(bulkDone-bulkOk)+"\n"+bulkLog.toString();
        prefs.edit().putString("bulk_diagnostic",bulkReport).apply();
    }
    private void nextBulk(){
        if(!bulkDiagnosing||destroying)return;
        String a=bulkQueue.poll();
        if(a==null){finishBulk(false);return;}
        final int generation=bulkGeneration;
        setStatus("UUID: "+(bulkDone+1)+" / "+bulkTotal+" · "+a);
        ble.run(a,null,null,(ok,msg)->{
            if(!bulkDiagnosing||generation!=bulkGeneration||destroying)return;
            bulkDone++;if(ok)bulkOk++;
            bulkLog.append("\n---\n").append(bulkInfo.get(a)).append(ok?"":"GATT error: ").append(msg).append('\n');
            updateBulkReport("IN PROGRESS");
            if(!destroying)render(true);
            ui.postDelayed(()->{if(generation==bulkGeneration)nextBulk();},200);
        });
    }
    private void finishBulk(boolean cancelled){
        if(!bulkDiagnosing)return;
        bulkDiagnosing=false;bulkGeneration++;bulkQueue.clear();
        if(ble.busy())ble.cancel();
        updateBulkReport(cancelled?"STOPPED":"COMPLETE");
        setStatus((cancelled?"Диагностика остановлена: ":"UUID-отчёт готов: ")+bulkDone+" / "+bulkTotal+" · успешно "+bulkOk);
        if(!destroying)render(true);
    }

    private void addFound(Found f,String section){if(!LuxnetDiscovery.controller(f.role))return;if(!lamps.containsKey(f.address)){Lamp l=new Lamp(f.address,nextLabel(),section);l.role=f.role.name();lamps.put(l.address,l);}}
    private void addAll(){List<Found> list=candidates();if(list.isEmpty()){setStatus("Контроллеры светильников пока не найдены");return;}String[] opts=sections.toArray(new String[0]);new AlertDialog.Builder(this).setTitle("Добавить "+list.size()+" найденных контроллеров").setItems(opts,(d,w)->{for(Found f:list)addFound(f,opts[w]);save();setStatus("Каталог: "+lamps.size()+" ламп");render(true);}).show();}
    private void probe(String address){if(running||bulkDiagnosing||ble.busy()){setStatus("Bluetooth занят");return;}if(!ready(false))return;stopScan(false);Found f=found.get(address);String head="LUMEN BLE diagnostic\nAddress: "+address+"\n"+(f==null?"Advertisement: not captured; scan first\n":"Name: "+f.name+"\nRSSI: "+f.rssi+"\nConnectable: "+f.connectable+"\nAdvertisement: "+f.packet+"\n");setStatus("Чтение GATT · "+address);ble.run(address,null,null,(ok,msg)->{report=head+(ok?"":"GATT error: ")+msg;prefs.edit().putString("last_diagnostic",report).apply();setStatus(ok?"Диагностика готова":"GATT не считан; реклама сохранена, если доступна");if(!destroying){screen="driver";render(false);}});}
    private void driverScreen(){LinearLayout c=card();heading(c,"Драйвер Luxnet");addButton(c,"Прочитать данные ближайшего LightSen",this::readNearestSensor,false);addButton(c,"Прослушать ближайший LightSen (30 с)",this::listenNearestSensor,false);diagnosticButtons(c);note(c,"GATT семейства Luxnet обнаружен. UUID не раскрывают команды управления. LightSen отделены от контроллеров; неизвестные команды не отправляются.");note(c,verified?"Статус: оператор проверил команды на одной лампе.":"Статус: требуется профиль и физическая проверка ON/OFF.");if(profile!=null)note(c,"Service: "+profile.service+"\nCharacteristic: "+profile.characteristic+"\nON: "+DriverProfile.hex(profile.command(true))+"\nOFF: "+DriverProfile.hex(profile.command(false)));
        addButton(c,"Настроить известный GATT-профиль",this::profileDialog,false);
        if(profile!=null&&!verified){note(c,"Проверка: "+(testBits==3?"обе команды переданы на одну лампу":"отправьте ON и OFF на одну лампу через её карточку"));Button v=button("Подтвердить реальную работу лампы",this::verifyProfile,true);v.setEnabled(testBits==3&&!running&&!bulkDiagnosing&&!ble.busy());c.addView(v);}
        if(profile!=null)addButton(c,"Снять подтверждение / удалить профиль",()->{if(running||bulkDiagnosing||ble.busy()){setStatus("Bluetooth занят");return;}new AlertDialog.Builder(this).setTitle("Удалить профиль?").setMessage("Массовое управление будет заблокировано.").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{profile=null;verified=false;testBits=0;testAddress=null;saveProfile();render(true);}).show();},false);
        LinearLayout diag=card();heading(diag,"Диагностика");note(diag,report.isEmpty()?"Выберите устройство на вкладке поиска и нажмите «Считать UUID / реклама BLE». Обычная диагностика не отправляет команды; прослушивание включает только стандартную подписку BLE CCCD.":report);if(!report.isEmpty()){addButton(diag,"Скопировать отчёт",()->{android.content.ClipboardManager cm=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);if(cm!=null){cm.setPrimaryClip(ClipData.newPlainText("LUMEN BLE",report));setStatus("Отчёт скопирован");}},false);addButton(diag,"Поделиться отчётом",()->{Intent i=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,report);startActivity(Intent.createChooser(i,"Отправить диагностику"));},true);}
        note(diag,"Этот выпуск поддерживает BLE GATT. Если LightSen использует широковещательный, Mesh или закрытый протокол, потребуется отдельный транспорт. Сохранённые адреса могут изменяться у устройств с приватными адресами.");
    }
    private void profileDialog(){if(running||bulkDiagnosing||ble.busy()){setStatus("Bluetooth занят");return;}LinearLayout c=dialogBody();note(c,"Введите только известные параметры протокола именно ваших светильников. Не используйте случайные значения.");EditText service=field(c,"UUID сервиса",profile==null?"00001700-6c77-2d74-656e-2d74756f6373":profile.service.toString()),ch=field(c,"UUID характеристики",profile==null?"00001701-6c77-2d74-656e-2d74756f6373":profile.characteristic.toString()),on=field(c,"ON HEX (1–20 байт)",profile==null?"":DriverProfile.hex(profile.command(true))),off=field(c,"OFF HEX (1–20 байт)",profile==null?"":DriverProfile.hex(profile.command(false)));AlertDialog dialog=new AlertDialog.Builder(this).setTitle("GATT-профиль").setView(c).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{try{profile=new DriverProfile(service.getText().toString(),ch.getText().toString(),on.getText().toString(),off.getText().toString());verified=false;testBits=0;testAddress=null;saveProfile();dialog.dismiss();render(true);}catch(Exception e){setStatus("Некорректный профиль: "+e.getMessage());Toast.makeText(this,"Проверьте UUID и HEX: "+e.getMessage(),Toast.LENGTH_LONG).show();}}));dialog.show();}
    private void verifyProfile(){if(testBits!=3||profile==null||running||bulkDiagnosing||ble.busy())return;new AlertDialog.Builder(this).setTitle("Подтвердить драйвер?").setMessage("Вы лично убедились, что одна и та же лампа физически включилась и выключилась по командам? Подтверждение разблокирует секции и весь каталог. Ответ GATT сам по себе не доказывает состояние света.").setNegativeButton("Нет",null).setPositiveButton("Да, проверено",(d,w)->{verified=true;saveProfile();setStatus("Профиль подтверждён оператором");render(true);}).show();}
    private void individual(Lamp l,boolean power){if(!canControl(l)||profile==null||running||bulkDiagnosing||ble.busy()||!ready(false))return;if(!verified){new AlertDialog.Builder(this).setTitle("Тест одной лампы").setMessage(l.label+" · "+(power?"ON":"OFF")+". Отправляется только заданная команда профиля. Наблюдайте за этой лампой.").setNegativeButton("Отмена",null).setPositiveButton("Отправить",(d,w)->sendOne(l,power)).show();}else sendOne(l,power);}
    private void sendOne(Lamp l,boolean power){if(!canControl(l)||profile==null||running||bulkDiagnosing||ble.busy()||!ready(false))return;stopScan(false);setStatus("Команда · "+l.label);if(!verified&&!l.address.equals(testAddress)){testAddress=l.address;testBits=0;}ble.run(l.address,profile,power,(ok,msg)->{results.put(l.address,msg);if(ok&&!verified&&l.address.equals(testAddress))testBits|=power?1:2;setStatus(l.label+": "+msg);refreshCatalog();});refreshCatalog();}
    private void confirmBatch(String section,boolean power){if(!verified||profile==null||running||bulkDiagnosing||ble.busy())return;List<Lamp> list=controlLamps(section);if(list.isEmpty()||!ready(false))return;new AlertDialog.Builder(this).setTitle((power?"Включить":"Выключить")+" · "+list.size()+" ламп?").setMessage((section==null?"Весь каталог":section)+". Команды отправляются по очереди. Не используйте для аварийного освещения.").setNegativeButton("Отмена",null).setPositiveButton("Выполнить",(d,w)->startBatch(list,power)).show();}
    private void startBatch(List<Lamp> list,boolean power){if(!verified||profile==null||running||bulkDiagnosing||ble.busy()||!ready(false))return;stopScan(false);queue.clear();for(Lamp l:list)if(canControl(l))queue.add(l);if(queue.isEmpty())return;batchTotal=queue.size();batchOk=0;batchFailed=0;batchPower=power;running=true;batchGeneration++;nextBatch();refreshCatalog();}
    private void nextBatch(){if(!running||destroying)return;Lamp l=queue.poll();if(l==null){running=false;setStatus("Завершено: передано "+batchOk+", ошибок "+batchFailed+". Физическое состояние не считано.");refreshCatalog();return;}setStatus("Очередь "+(batchOk+batchFailed+1)+" / "+batchTotal+" · "+l.label);ble.run(l.address,profile,batchPower,(ok,msg)->{if(!running||destroying)return;results.put(l.address,msg);if(ok)batchOk++;else batchFailed++;refreshCatalog();int generation=batchGeneration;ui.postDelayed(()->{if(generation==batchGeneration)nextBatch();},200);});}
    private void cancelBatch(){running=false;batchGeneration++;queue.clear();ble.cancel();setStatus("Очередь остановлена · передано "+batchOk+" · ошибок "+batchFailed);refreshCatalog();}
    @Override protected void onStop(){super.onStop();stopScan(false);if(bulkDiagnosing)finishBulk(true);if(running)cancelBatch();else if(ble!=null&&ble.busy())ble.cancel();}
    @Override protected void onDestroy(){destroying=true;if(bulkDiagnosing)finishBulk(true);running=false;queue.clear();stopScan(false);if(ble!=null)ble.cancel();ui.removeCallbacksAndMessages(null);super.onDestroy();}
}
