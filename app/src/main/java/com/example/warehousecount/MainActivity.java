package com.example.warehousecount;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private SQLiteDatabase db;
    private android.content.SharedPreferences prefs;
    private TextView activeLocationText, lastScanText;
    private LinearLayout recordsContainer;
    private EditText searchInput;
    private String activeLocation = "";
    private String lastPart = "";
    private String lastLocation = "";
    private int previousQuantity = -1;
    private boolean previousWasNew = false;

    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("warehouse_count", MODE_PRIVATE);
        activeLocation = prefs.getString("active_location", "");
        db = openOrCreateDatabase("warehouse_count.db", MODE_PRIVATE, null);
        db.execSQL("CREATE TABLE IF NOT EXISTS inventory (id INTEGER PRIMARY KEY AUTOINCREMENT, location TEXT NOT NULL, part TEXT NOT NULL, quantity INTEGER NOT NULL, updated_at TEXT, UNIQUE(location, part))");
        buildScreen();
        refreshRecords("");
    }

    private TextView text(String value, int size, boolean bold) {
        TextView t = new TextView(this); t.setText(value); t.setTextSize(size);
        if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setTextColor(0xFF202A35); t.setPadding(0, dp(5), 0, dp(5)); return t;
    }

    private Button button(String label) {
        Button b = new Button(this); b.setText(label); b.setAllCaps(false);
        b.setTextSize(15); return b;
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(14), dp(16), dp(24)); root.setBackgroundColor(0xFFF4F6F8);
        scroll.addView(root);

        TextView heading = text("Warehouse Count", 25, true); heading.setTextColor(0xFF123B63); root.addView(heading);
        root.addView(text("Offline inventory counting", 14, false));

        LinearLayout activeCard = card();
        activeCard.addView(text("ACTIVE LOCATION", 12, true));
        activeLocationText = text(activeLocation.isEmpty() ? "No location selected" : activeLocation, 23, true);
        activeLocationText.setTextColor(0xFF1565C0); activeCard.addView(activeLocationText); root.addView(activeCard);

        Button scanLocation = button("Scan Location");
        scanLocation.setOnClickListener(v -> startScan("LOCATION")); root.addView(scanLocation);
        Button scanPart = button("Scan Part Number");
        scanPart.setOnClickListener(v -> {
            if (activeLocation.isEmpty()) { toast("Scan a Location first"); return; }
            startScan("PART");
        }); root.addView(scanPart);

        LinearLayout lastCard = card();
        lastScanText = text("Last scanned Part Number: —", 15, true); lastCard.addView(lastScanText);
        root.addView(lastCard);

        LinearLayout tools = new LinearLayout(this); tools.setOrientation(LinearLayout.HORIZONTAL);
        Button undo = button("Undo last scan"); undo.setOnClickListener(v -> undoLast());
        Button export = button("Export CSV"); export.setOnClickListener(v -> exportCsv());
        tools.addView(undo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        tools.addView(export, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(tools);

        root.addView(text("Search Part Number or Location", 14, true));
        searchInput = new EditText(this); searchInput.setSingleLine(true); searchInput.setHint("Type to filter records"); root.addView(searchInput);
        searchInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            public void onTextChanged(CharSequence s, int st, int before, int count) { refreshRecords(s.toString()); }
            public void afterTextChanged(Editable e) {}
        });
        root.addView(text("Inventory records", 19, true));
        recordsContainer = new LinearLayout(this); recordsContainer.setOrientation(LinearLayout.VERTICAL); root.addView(recordsContainer);
        setContentView(scroll);
        updateActiveLocation();
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(10), dp(14), dp(10)); c.setBackgroundColor(0xFFFFFFFF);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.setMargins(0, dp(10), 0, dp(10)); c.setLayoutParams(p); return c;
    }

    private void startScan(String mode) {
        IntentIntegrator integrator = new IntentIntegrator(this);
        integrator.setDesiredBarcodeFormats(IntentIntegrator.ALL_CODE_TYPES);
        integrator.setPrompt(mode.equals("LOCATION") ? "Scan 8-digit Location barcode" : "Scan Part Number barcode");
        integrator.setBeepEnabled(true); integrator.setOrientationLocked(true);
        integrator.setBarcodeImageEnabled(false); integrator.setCaptureActivity(com.journeyapps.barcodescanner.CaptureActivity.class);
        integrator.addExtra("SCAN_MODE", mode);
        integrator.initiateScan();
        prefs.edit().putString("scan_mode", mode).apply();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        IntentResult result = IntentIntegrator.parseActivityResult(requestCode, resultCode, data);
        if (result != null) {
            if (result.getContents() != null) {
                String value = result.getContents().trim();
                String mode = prefs.getString("scan_mode", "PART");
                if (mode.equals("LOCATION")) handleLocation(value); else handlePart(value);
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    private void handleLocation(String value) {
        if (!value.matches("[0-9]{8}")) { toast("Rejected: Location must contain exactly 8 digits"); return; }
        if (!activeLocation.isEmpty() && !activeLocation.equals(value) && countForLocation(activeLocation) > 0) {
            new AlertDialog.Builder(this).setTitle("Change active location?")
                .setMessage("Existing records for " + activeLocation + " will be kept. Switch to " + value + "?")
                .setNegativeButton("Cancel", (d, w) -> {})
                .setPositiveButton("Switch", (d, w) -> setActiveLocation(value)).show();
        } else setActiveLocation(value);
    }

    private void setActiveLocation(String value) {
        activeLocation = value; prefs.edit().putString("active_location", value).apply();
        updateActiveLocation(); toast("Active location: " + value);
    }

    private void updateActiveLocation() { if (activeLocationText != null) activeLocationText.setText(activeLocation.isEmpty() ? "No location selected" : activeLocation); }

    private void handlePart(String part) {
        if (activeLocation.isEmpty()) { toast("Scan a Location first"); return; }
        if (!part.matches("[A-Za-z0-9]+") || !part.matches(".*[A-Za-z].*")) {
            toast("Rejected: Part Number must contain letters and digits only, with at least one letter"); return;
        }
        Cursor c = db.rawQuery("SELECT quantity FROM inventory WHERE location=? AND part=?", new String[]{activeLocation, part});
        if (c.moveToFirst()) {
            int old = c.getInt(0); c.close();
            db.execSQL("UPDATE inventory SET quantity=?, updated_at=? WHERE location=? AND part=?", new Object[]{old + 1, now(), activeLocation, part});
            rememberUndo(activeLocation, part, old, false);
            onPartScanned(part, old + 1); toast(part + ": quantity increased to " + (old + 1)); refreshRecords(searchInput == null ? "" : searchInput.getText().toString());
        } else {
            c.close(); showFirstQuantityDialog(part);
        }
    }

    private void showFirstQuantityDialog(String part) {
        EditText quantityInput = new EditText(this); quantityInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        quantityInput.setHint("Enter counted quantity"); quantityInput.setText("1");
        new AlertDialog.Builder(this).setTitle("First scan: " + part).setMessage("Enter quantity")
            .setView(quantityInput).setNegativeButton("Cancel", (d, w) -> {})
            .setPositiveButton("Save", (d, w) -> {
                String raw = quantityInput.getText().toString().trim();
                try {
                    int qty = Integer.parseInt(raw);
                    if (qty < 0) { toast("Quantity cannot be negative"); return; }
                    db.execSQL("INSERT OR REPLACE INTO inventory(location,part,quantity,updated_at) VALUES(?,?,?,?)", new Object[]{activeLocation, part, qty, now()});
                    rememberUndo(activeLocation, part, 0, true); onPartScanned(part, qty);
                    toast("Saved " + part + " — quantity " + qty); refreshRecords(searchInput == null ? "" : searchInput.getText().toString());
                } catch (Exception ex) { toast("Enter a valid whole number"); }
            }).show();
    }

    private void onPartScanned(String part, int qty) { lastPart = part; lastLocation = activeLocation; if (lastScanText != null) lastScanText.setText("Last scanned: " + part + " | Qty: " + qty + " | Location: " + activeLocation); }
    private void rememberUndo(String location, String part, int oldQty, boolean wasNew) { lastLocation = location; lastPart = part; previousQuantity = oldQty; previousWasNew = wasNew; }

    private void undoLast() {
        if (lastPart.isEmpty() || previousQuantity < 0) { toast("No scan to undo"); return; }
        if (previousWasNew) db.execSQL("DELETE FROM inventory WHERE location=? AND part=?", new Object[]{lastLocation, lastPart});
        else db.execSQL("UPDATE inventory SET quantity=?, updated_at=? WHERE location=? AND part=?", new Object[]{previousQuantity, now(), lastLocation, lastPart});
        toast("Last scan undone"); previousQuantity = -1; lastPart = ""; lastScanText.setText("Last scanned Part Number: —"); refreshRecords(searchInput.getText().toString());
    }

    private int countForLocation(String location) {
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM inventory WHERE location=?", new String[]{location}); int n = 0;
        if (c.moveToFirst()) n = c.getInt(0); c.close(); return n;
    }

    private String now() { return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()); }

    private void refreshRecords(String filter) {
        if (recordsContainer == null) return;
        recordsContainer.removeAllViews();
        Cursor c = db.rawQuery("SELECT location,part,quantity FROM inventory WHERE location LIKE ? OR part LIKE ? ORDER BY location,part", new String[]{"%" + filter + "%", "%" + filter + "%"});
        int count = 0;
        while (c.moveToNext()) {
            String loc = c.getString(0), part = c.getString(1); int qty = c.getInt(2); count++;
            LinearLayout row = card();
            row.addView(text("Location: " + loc, 13, true));
            row.addView(text("Part Number: " + part, 15, true));
            row.addView(text("Quantity: " + qty, 14, false));
            LinearLayout actions = new LinearLayout(this); actions.setOrientation(LinearLayout.HORIZONTAL);
            Button edit = button("Edit quantity"); edit.setOnClickListener(v -> editQuantity(loc, part, qty));
            Button delete = button("Delete"); delete.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setMessage("Delete " + part + " from " + loc + "?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete", (dialog, which) -> {
                        db.execSQL("DELETE FROM inventory WHERE location=? AND part=?", new Object[]{loc, part});
                        refreshRecords(searchInput.getText().toString()); toast("Record deleted");
                    }).show());
            actions.addView(edit, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            actions.addView(delete, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            row.addView(actions); recordsContainer.addView(row);
        }
        c.close();
        if (count == 0) recordsContainer.addView(text("No matching records", 14, false));
    }

    private void editQuantity(String loc, String part, int current) {
        EditText input = new EditText(this); input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER); input.setText(String.valueOf(current));
        new AlertDialog.Builder(this).setTitle("Edit quantity").setView(input).setNegativeButton("Cancel", null).setPositiveButton("Save", (d, w) -> {
            try { int q = Integer.parseInt(input.getText().toString().trim()); if (q < 0) throw new NumberFormatException();
                db.execSQL("UPDATE inventory SET quantity=?,updated_at=? WHERE location=? AND part=?", new Object[]{q, now(), loc, part}); refreshRecords(searchInput.getText().toString()); toast("Quantity updated");
            } catch (Exception e) { toast("Enter a valid non-negative quantity"); }
        }).show();
    }

    private void exportCsv() {
        Cursor c = db.rawQuery("SELECT location,part,quantity,updated_at FROM inventory ORDER BY location,part", null);
        StringBuilder csv = new StringBuilder("Location,Part Number,Quantity,Updated At\n");
        while (c.moveToNext()) csv.append(csvCell(c.getString(0))).append(',').append(csvCell(c.getString(1))).append(',').append(c.getInt(2)).append(',').append(csvCell(c.getString(3))).append('\n');
        c.close();
        Intent send = new Intent(Intent.ACTION_SEND); send.setType("text/csv"); send.putExtra(Intent.EXTRA_SUBJECT, "Warehouse Count Export"); send.putExtra(Intent.EXTRA_TEXT, csv.toString());
        startActivity(Intent.createChooser(send, "Export inventory CSV"));
    }

    private String csvCell(String s) { return "\"" + (s == null ? "" : s.replace("\"", "\"\"")) + "\""; }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }

    @Override protected void onDestroy() { super.onDestroy(); if (db != null && db.isOpen()) db.close(); }
}
