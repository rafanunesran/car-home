package com.rafa.carhome;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Gaveta com todos os apps. Toque abre; toque longo fixa ou remove da barra. */
public class AppsActivity extends Activity {

    static final class App {
        String label, pkg, cls;
        Drawable icon;
    }

    private final List<App> all = new ArrayList<>();
    private final List<App> shown = new ArrayList<>();
    private BaseAdapter adapter;
    private GridView grid;
    private GestureDetector swipe;
    private TextView empty;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = Ui.dp(this, 20);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, 0);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = Ui.button(this, "←", Ui.CARD, Ui.TEXT);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        top.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 64), Ui.dp(this, 56)));

        EditText search = new EditText(this);
        search.setHint("Buscar app");
        search.setTextSize(20);
        search.setTextColor(Ui.TEXT);
        search.setHintTextColor(Ui.MUTED);
        search.setSingleLine(true);
        search.setBackground(Ui.pill(this, Ui.CARD));
        search.setPadding(pad, 0, pad, 0);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, Ui.dp(this, 56), 1);
        slp.leftMargin = Ui.dp(this, 12);
        top.addView(search, slp);
        root.addView(top);

        TextView hint = Ui.text(this, "Toque longo em um app para ver as informa\u00e7\u00f5es dele. Arraste para baixo para voltar.", 14, Ui.MUTED, false);
        hint.setPadding(Ui.dp(this, 4), Ui.dp(this, 12), 0, Ui.dp(this, 8));
        root.addView(hint);

        swipe = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dy = e2.getY() - e1.getY(), dx = e2.getX() - e1.getX();
                boolean atTop = grid == null || !grid.canScrollVertically(-1);
                if (atTop && dy > Ui.dp(AppsActivity.this, 100) && Math.abs(dy) > Math.abs(dx) * 1.5f) { finish(); return true; }
                return false;
            }
        });
        grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(Ui.dp(this, 110));
        grid.setVerticalSpacing(Ui.dp(this, 12));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(android.R.color.transparent);
        // 9.8: busca sem resultado mostrava a tela vazia
        android.widget.FrameLayout gridBox = new android.widget.FrameLayout(this);
        gridBox.addView(grid, new android.widget.FrameLayout.LayoutParams(-1, -1));
        empty = Ui.text(this, "Nenhum app com esse nome", 18, Ui.MUTED, false);
        empty.setGravity(Gravity.CENTER_HORIZONTAL);
        empty.setPadding(0, Ui.dp(this, 48), 0, 0);
        empty.setVisibility(View.GONE);
        gridBox.addView(empty, new android.widget.FrameLayout.LayoutParams(-1, -2));
        root.addView(gridBox, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        loadApps();
        adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View v, ViewGroup parent) {
                LinearLayout cell;
                if (v == null) {
                    cell = new LinearLayout(AppsActivity.this);
                    cell.setOrientation(LinearLayout.VERTICAL);
                    cell.setGravity(Gravity.CENTER_HORIZONTAL);
                    int p = Ui.dp(AppsActivity.this, 8);
                    cell.setPadding(p, p, p, p);
                    ImageView iv = new ImageView(AppsActivity.this);
                    int s = Ui.dp(AppsActivity.this, 64);
                    cell.addView(iv, new LinearLayout.LayoutParams(s, s));
                    TextView tv = Ui.text(AppsActivity.this, "", 14, Ui.TEXT, false);
                    tv.setGravity(Gravity.CENTER);
                    tv.setMaxLines(2);
                    tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    tv.setPadding(0, Ui.dp(AppsActivity.this, 8), 0, 0);
                    cell.addView(tv);
                } else {
                    cell = (LinearLayout) v;
                }
                App a = shown.get(i);
                ((ImageView) cell.getChildAt(0)).setImageDrawable(a.icon);
                ((TextView) cell.getChildAt(1)).setText(a.label);
                return cell;
            }
        };
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int i, long id) {
                App a = shown.get(i);
                Intent it = new Intent(Intent.ACTION_MAIN);
                it.addCategory(Intent.CATEGORY_LAUNCHER);
                it.setClassName(a.pkg, a.cls);
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                try { startActivity(it); finish(); }
                catch (Exception e) { Toast.makeText(AppsActivity.this, "Não foi possível abrir", Toast.LENGTH_SHORT).show(); }
            }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int i, long id) {
                showAppMenu(shown.get(i));
                return true;
            }
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { filter(s.toString()); }
        });
    }

    private void showAppMenu(final App a) {
        Intent it = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg));
        try { startActivity(it); } catch (Exception ignored) {}
    }

    @Override public void finish() {
        super.finish();
        overridePendingTransition(R.anim.stay, R.anim.slide_down);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        swipe.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    private void loadApps() {
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
        for (ResolveInfo r : list) {
            if (getPackageName().equals(r.activityInfo.packageName)) continue;
            App a = new App();
            a.label = String.valueOf(r.loadLabel(pm));
            a.pkg = r.activityInfo.packageName;
            a.cls = r.activityInfo.name;
            a.icon = r.loadIcon(pm);
            all.add(a);
        }
        final Collator col = Collator.getInstance(new Locale("pt", "BR"));
        Collections.sort(all, new Comparator<App>() {
            @Override public int compare(App x, App y) { return col.compare(x.label, y.label); }
        });
        shown.addAll(all);
    }

    /** Sem acento e minusculo: "configuracoes" acha "Configurações". */
    static String plain(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }

    private void filter(String q) {
        q = plain(q.trim());
        shown.clear();
        for (App a : all) {
            if (q.isEmpty() || plain(a.label).contains(q)) shown.add(a);
        }
        adapter.notifyDataSetChanged();
        empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
    }
}
