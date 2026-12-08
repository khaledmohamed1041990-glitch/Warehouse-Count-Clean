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
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private SQLiteDatabase db;
    private android.content.SharedPreferences prefs;
    private TextView activeLocationText, lastScanText, scanModeText;
    private LinearLayout recordsContainer;
    private EditText searchInput, scannerInput;
    private String activeLocation = "";
    private String lastPart = "";
    private String lastLocation = "";
    private String scanMode = "";
    private int previousQuantity = -1;
    private boolean previousWasNew = false;

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("warehouse_count", MODE_PRIVATE);
        activeLocation = prefs.getString("active_location", "");
        db = openOrCreateDatabase("warehouse_count.db", MODE_PRIVATE, null);
        db.execSQL("CREATE TABLE IF NOT EXISTS inventory (id INTEGER PRIMARY KEY AUTOINCREMENT, location TEXT NOT NULL, part TEXT NOT NULL, quantity INTEGER NOT NULL, updated_at TEXT, UNIQUE(location, part))");
        buildScreen();
        refreshRecords("");

        // Start in the most useful mode: scan a location first, then scan parts.
        setScanMode(activeLocation.isEmpty() ? "LOCATION" : "PART", false);
    }

    private TextView text(String value, int size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setTextColor(0xFF202A35);
        t.setPadding(0, dp(5), 0, dp(5));
        return t;
    }

    private Button button(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        return b;
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(14), dp(16), dp(24));
        root.setBackgroundColor(0xFFF4F6F8);
        scroll.addView(root);

        TextView heading = text("Warehouse Count", 25, true);
        heading.setTextColor(0xFF123B63);
        root.addView(heading);
        root.addView(text("Offline inventory counting", 14, false));

        LinearLayout activeCard = card();
        activeCard.addView(text("ACTIVE LOCATION", 12, true));
        activeLocationText = text(activeLocation.isEmpty() ? "No location selected" : activeLocation, 23, true);
        activeLocationText.setTextColor(0xFF1565C0);
        activeCard.addView(activeLocationText);
        root.addView(activeCard);

        Button scanLocation = button("Scan Location");
        scanLocation.setOnClickListener(v -> setScanMode("LOCATION", true));
        root.addView(scanLocation);

        Button scanPart = button("Scan Part Number");
        scanPart.setOnClickListener(v -> {
            if (activeLocation.isEmpty()) {
                toast("Scan a Location first");
                setScanMode("LOCATION", false);
                return;
            }
            setScanMode("PART", true);
        });
        root.addView(scanPart);

        // Honeywell Keyboard Wedge types the barcode into this field and sends Enter.
        LinearLayout scannerCard = card();
        scannerCard.addView(text("BARCODE SCANNER", 12, true));
        scanModeText = text("Scanner mode: Not selected", 14, true);
        scanModeText.setTextColor(0xFF1565C0);
        scannerCard.addView(scanModeText);

        scannerInput = new EditText(this);
        // Keep one visible line, but allow a CR/LF suffix to reach the TextWatcher.
        scannerInput.setSingleLine(false);
        scannerInput.setMaxLines(1);
        scannerInput.setTextSize(18);
        scannerInput.setHint("Tap a scan button, then scan with the device trigger");
        scannerInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        scannerInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        scannerInput.setShowSoftInputOnFocus(false);
        scannerInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { }
            public void afterTextChanged(Editable editable) {
                if (editable.toString().contains("\n") || editable.toString().contains("\r")) {
                    processScannerInput();
                }
            }
        });
        scannerInput.setOnEditorActionListener((v, actionId, event) -> {
            boolean enterKey = event != null
                    && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_UP;
            boolean imeAction = actionId == EditorInfo.IME_ACTION_DONE
                    || actionId == EditorInfo.IME_ACTION_GO
                    || actionId == EditorInfo.IME_ACTION_NEXT
                    || actionId == EditorInfo.IME_ACTION_UNSPECIFIED;
            if (enterKey || imeAction) {
                processScannerInput();
                return true;
            }
            return false;
        });
        scannerInput.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_ENTER) {
                if (event.getAction() == KeyEvent.ACTION_UP) processScannerInput();
                return true;
            }
            return false;
        });
        scannerCard.addView(scannerInput);
        root.addView(scannerCard);

        LinearLayout lastCard = card();
        lastScanText = text("Last scanned Part Number: —", 15, true);
        lastCard.addView(lastScanText);
        root.addView(lastCard);

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        Button undo = button("Undo last scan");
        undo.setOnClickListener(v -> undoLast());
        Button export = button("Export CSV");
        export.setOnClickListener(v -> exportCsv());
        tools.addView(undo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        tools.addView(export, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(tools);

        root.addView(text("Search Part Number or Location", 14, true));
        searchInput = new EditText(this);
        searchInput.setSingleLine(true);
        searchInput.setHint("Type to filter records");
        root.addView(searchInput);
        searchInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int a) { }
            public void onTextChanged(CharSequence s, int st, int before, int count) {
                refreshRecords(s.toString());
            }
            public void afterTextChanged(Editable e) { }
        });

        root.addView(text("Inventory records", 19, true));
        recordsContainer = new LinearLayout(this);
        recordsContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(recordsContainer);
        setContentView(scroll);
        updateActiveLocation();
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(10), dp(14), dp(10));
        c.setBackgroundColor(0xFFFFFFFF);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, dp(10), 0, dp(10));
        c.setLayoutParams(p);
        return c;
    }

    private void setScanMode(String mode, boolean showToast) {
        scanMode = mode;
        if (scanModeText != null) {
            scanModeText.setText(mode.equals("LOCATION")
                    ? "Scanner mode: LOCATION — scan an 8-digit code"
                    : "Scanner mode: PART NUMBER — scan a part code");
        }
        focusScannerInput();
        if (showToast) {
            toast(mode.equals("LOCATION")
                    ? "Ready: scan Location barcode"
                    : "Ready: scan Part Number barcode");
        }
    }

    private void focusScannerInput() {
        if (scannerInput != null) {
            scannerInput.post(() -> {
                scannerInput.requestFocus();
                scannerInput.setSelection(scannerInput.getText().length());
            });
        }
    }

    private void processScannerInput() {
        if (scannerInput == null) return;
        String value = scannerInput.getText().toString().replace("\r", "").replace("\n", "");
        scannerInput.setText("");
        if (value.isEmpty()) return;

        if (scanMode.isEmpty()) {
            toast("Select Scan Location or Scan Part Number first");
            return;
        }

        if (scanMode.equals("LOCATION")) {
            handleLocation(value);
        } else {
            handlePart(value);
        }
    }

    private void handleLocation(String value) {
        if (!value.matches("[0-9]{8}")) {
            toast("Rejected: Location must contain exactly 8 digits");
            focusScannerInput();
            return;
        }
        if (!activeLocation.isEmpty() && !activeLocation.equals(value) && countForLocation(activeLocation) > 0) {
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle("Change active location?")
                    .setMessage("Existing records for " + activeLocation + " will be kept. Switch to " + value + "?")
                    .setNegativeButton("Cancel", (d, w) -> { })
                    .setPositiveButton("Switch", (d, w) -> setActiveLocation(value))
                    .create();
            dialog.setOnDismissListener(d -> focusScannerInput());
            dialog.show();
        } else {
            setActiveLocation(value);
        }
    }

    private void setActiveLocation(String value) {
        activeLocation = value;
        prefs.edit().putString("active_location", value).apply();
        updateActiveLocation();
        toast("Active location: " + value);
        // After scanning a location, automatically prepare for part-number scans.
        setScanMode("PART", false);
    }

    private void updateActiveLocation() {
        if (activeLocationText != null) {
            activeLocationText.setText(activeLocation.isEmpty() ? "No location selected" : activeLocation);
        }
    }

    private void handlePart(String part) {
        if (activeLocation.isEmpty()) {
            toast("Scan a Location first");
            setScanMode("LOCATION", false);
            return;
        }
        if (!part.matches("[A-Za-z0-9]+") || !part.matches(".*[A-Za-z].*")) {
            toast("Rejected: Part Number must contain letters and digits only, with at least one letter");
            focusScannerInput();
            return;
        }

        Cursor c = db.rawQuery("SELECT quantity FROM inventory WHERE location=? AND part=?",
                new String[]{activeLocation, part});
        if (c.moveToFirst()) {
            int old = c.getInt(0);
            c.close();
            db.execSQL("UPDATE inventory SET quantity=?, updated_at=? WHERE location=? AND part=?",
                    new Object[]{old + 1, now(), activeLocation, part});
            rememberUndo(activeLocation, part, old, false);
            onPartScanned(part, old + 1);
            toast(part + ": quantity increased to " + (old + 1));
            refreshRecords(searchInput == null ? "" : searchInput.getText().toString());
        } else {
            c.close();
            showFirstQuantityDialog(part);
        }
    }

    private void showFirstQuantityDialog(String part) {
        EditText quantityInput = new EditText(this);
        quantityInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        quantityInput.setHint("Enter counted quantity");
        quantityInput.setText("1");

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("First scan: " + part)
                .setMessage("Enter quantity")
                .setView(quantityInput)
                .setNegativeButton("Cancel", (d, w) -> { })
                .setPositiveButton("Save", (d, w) -> {
                    String raw = quantityInput.getText().toString().trim();
                    try {
                        int qty = Integer.parseInt(raw);
                        if (qty < 0) {
                            toast("Quantity cannot be negative");
                            return;
                        }
                        db.execSQL("INSERT OR REPLACE INTO inventory(location,part,quantity,updated_at) VALUES(?,?,?,?)",
                                new Object[]{activeLocation, part, qty, now()});
                        rememberUndo(activeLocation, part, 0, true);
                        onPartScanned(part, qty);
                        toast("Saved " + part + " — quantity " + qty);
                        refreshRecords(searchInput == null ? "" : searchInput.getText().toString());
                    } catch (Exception ex) {
                        toast("Enter a valid whole number");
                    }
                })
                .create();
        dialog.setOnDismissListener(d -> focusScannerInput());
        dialog.show();
    }

    private void onPartScanned(String part, int qty) {
        lastPart = part;
        lastLocation = activeLocation;
        if (lastScanText != null) {
            lastScanText.setText("Last scanned: " + part + " | Qty: " + qty + " | Location: " + activeLocation);
        }
    }

    private void rememberUndo(String location, String part, int oldQty, boolean wasNew) {
        lastLocation = location;
        lastPart = part;
        previousQuantity = oldQty;
        previousWasNew = wasNew;
    }

    private void undoLast() {
        if (lastPart.isEmpty() || previousQuantity < 0) {
            toast("No scan to undo");
            focusScannerInput();
            return;
        }
        if (previousWasNew) {
            db.execSQL("DELETE FROM inventory WHERE location=? AND part=?", new Object[]{lastLocation, lastPart});
        } else {
            db.execSQL("UPDATE inventory SET quantity=?, updated_at=? WHERE location=? AND part=?",
                    new Object[]{previousQuantity, now(), lastLocation, lastPart});
        }
        toast("Last scan undone");
        previousQuantity = -1;
        lastPart = "";
        lastScanText.setText("Last scanned Part Number: —");
        refreshRecords(searchInput.getText().toString());
        focusScannerInput();
    }

    private int countForLocation(String location) {
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM inventory WHERE location=?", new String[]{location});
        int n = 0;
        if (c.moveToFirst()) n = c.getInt(0);
        c.close();
        return n;
    }

    private String now() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
    }

    private void refreshRecords(String filter) {
        if (recordsContainer == null) return;
        recordsContainer.removeAllViews();
        Cursor c = db.rawQuery("SELECT location,part,quantity FROM inventory WHERE location LIKE ? OR part LIKE ? ORDER BY location,part",
                new String[]{"%" + filter + "%", "%" + filter + "%"});
        int count = 0;
        while (c.moveToNext()) {
            String loc = c.getString(0);
            String part = c.getString(1);
            int qty = c.getInt(2);
            count++;

            LinearLayout row = card();
            row.addView(text("Location: " + loc, 13, true));
            row.addView(text("Part Number: " + part, 15, true));
            row.addView(text("Quantity: " + qty, 14, false));

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            Button edit = button("Edit quantity");
            edit.setOnClickListener(v -> editQuantity(loc, part, qty));
            Button delete = button("Delete");
            delete.setOnClickListener(v -> {
                AlertDialog dialog = new AlertDialog.Builder(this)
                        .setMessage("Delete " + part + " from " + loc + "?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete", (d, w) -> {
                            db.execSQL("DELETE FROM inventory WHERE location=? AND part=?", new Object[]{loc, part});
                            refreshRecords(searchInput.getText().toString());
                            toast("Record deleted");
                        })
                        .create();
                dialog.setOnDismissListener(d -> focusScannerInput());
                dialog.show();
            });
            actions.addView(edit, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            actions.addView(delete, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            row.addView(actions);
            recordsContainer.addView(row);
        }
        c.close();
        if (count == 0) recordsContainer.addView(text("No matching records", 14, false));
    }

    private void editQuantity(String loc, String part, int current) {
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(current));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Edit quantity")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    try {
                        int q = Integer.parseInt(input.getText().toString().trim());
                        if (q < 0) throw new NumberFormatException();
                        db.execSQL("UPDATE inventory SET quantity=?,updated_at=? WHERE location=? AND part=?",
                                new Object[]{q, now(), loc, part});
                        refreshRecords(searchInput.getText().toString());
                        toast("Quantity updated");
                    } catch (Exception e) {
                        toast("Enter a valid non-negative quantity");
                    }
                })
                .create();
        dialog.setOnDismissListener(d -> focusScannerInput());
        dialog.show();
    }

    private void exportCsv() {
        Cursor c = db.rawQuery("SELECT location,part,quantity,updated_at FROM inventory ORDER BY location,part", null);
        StringBuilder csv = new StringBuilder("Location,Part Number,Quantity,Updated At\n");
        while (c.moveToNext()) {
            csv.append(csvCell(c.getString(0))).append(',')
                    .append(csvCell(c.getString(1))).append(',')
                    .append(c.getInt(2)).append(',')
                    .append(csvCell(c.getString(3))).append('\n');
        }
        c.close();
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/csv");
        send.putExtra(Intent.EXTRA_SUBJECT, "Warehouse Count Export");
        send.putExtra(Intent.EXTRA_TEXT, csv.toString());
        startActivity(Intent.createChooser(send, "Export inventory CSV"));
        focusScannerInput();
    }

    private String csvCell(String s) {
        return "\"" + (s == null ? "" : s.replace("\"", "\"\"")) + "\"";
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (db != null && db.isOpen()) db.close();
    }
}
