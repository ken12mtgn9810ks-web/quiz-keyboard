package jp.quiz.keyboard;

import android.inputmethodservice.InputMethodService;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.content.res.Configuration;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import org.json.*;
import java.util.*;
import java.text.Normalizer;
import com.atilika.kuromoji.ipadic.Tokenizer;

public class QuizIme extends InputMethodService {

    private static final int BG = 0xffeee6f5;
    private static final int KEY = 0xffffffff;
    private static final int FUNC = 0xffdfcfe9;
    private static final int PRESS = 0xffc9afd9;
    private static final int INK = 0xff594369;

    private String query = "";
    private int cursor = 0;
    private boolean loading = false;
    private boolean deleting = false;
    private boolean destroyed = false;

    private LinearLayout root, keys;
    private TextView search, status;
    private ListView resultList;

    private volatile ArrayList<Entry> data;
    private final ArrayList<Entry> matches =
        new ArrayList<>();

    private ResultAdapter adapter;

    private final Handler handler =
        new Handler(Looper.getMainLooper());

    private static class Entry {
        String q, a, normal, reading;

        Entry(String q, String a,
              String normal, String reading) {
            this.q = q;
            this.a = a;
            this.normal = normal;
            this.reading = reading;
        }
    }

    private final Runnable searchTask =
        () -> render();

    private final Runnable repeatDelete =
        new Runnable() {
            @Override
            public void run() {
                if (!deleting) return;
                deleteOne();
                handler.postDelayed(this, 65);
            }
        };

    private int dp(float n) {
        return Math.round(n *
            getResources().getDisplayMetrics().density);
    }

    private String norm(String s) {
        s = Normalizer.normalize(
            s, Normalizer.Form.NFKC
        ).toLowerCase(Locale.ROOT);

        StringBuilder b = new StringBuilder();

        for (char c : s.toCharArray()) {
            if (c >= 0x30a1 && c <= 0x30f6)
                c -= 96;

            if (Character.isLetterOrDigit(c)
                || c == 'ー')
                b.append(c);
        }

        return b.toString();
    }

    private byte[] readAsset() throws Exception {
        try (
            java.io.InputStream in =
                getAssets().open("quiz.json");

            java.io.ByteArrayOutputStream out =
                new java.io.ByteArrayOutputStream()
        ) {
            byte[] b = new byte[8192];
            int n;

            while ((n = in.read(b)) != -1)
                out.write(b, 0, n);

            return out.toByteArray();
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        load();
    }

    private void load() {
        if (loading || data != null) return;
        loading = true;

        new Thread(() -> {
            try {
                Tokenizer tok = new Tokenizer();

                JSONArray arr = new JSONArray(
                    new String(
                        readAsset(),
                        java.nio.charset.StandardCharsets.UTF_8
                    )
                );

                ArrayList<Entry> list =
                    new ArrayList<>();

                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);

                    String q = o.getString("q");
                    String a = o.getString("a");
                    String s = q + " " + a;

                    StringBuilder r =
                        new StringBuilder();

                    for (
                        com.atilika.kuromoji.ipadic.Token t :
                        tok.tokenize(s)
                    ) {
                        String y = t.getReading();

                        r.append(
                            y == null || y.equals("*")
                            ? t.getSurface() : y
                        );
                    }

                    list.add(new Entry(
                        q, a, norm(s),
                        norm(r.toString())
                    ));
                }

                handler.post(() -> {
                    if (destroyed) return;
                    data = list;
                    loading = false;
                    render();
                });

            } catch (Exception e) {
                handler.post(() -> {
                    loading = false;

                    if (!destroyed && status != null)
                        status.setText("データ読込失敗");
                });
            }
        }).start();
    }

    private GradientDrawable bg(int color) {
        GradientDrawable d =
            new GradientDrawable();

        d.setColor(color);
        d.setCornerRadius(dp(7));

        return d;
    }

    private TextView tile(
        String label, int color, float size
    ) {
        TextView t = new TextView(this);

        t.setText(label);
        t.setTextColor(INK);
        t.setTextSize(size);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setBackground(bg(color));

        return t;
    }

    @Override
    public View onCreateInputView() {

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(2), 0, dp(2), dp(2));

        boolean landscape =
            getResources().getConfiguration()
            .orientation ==
            Configuration.ORIENTATION_LANDSCAPE;

        int screenHeight;

        if (android.os.Build.VERSION.SDK_INT >= 30) {
            WindowManager wm =
                (WindowManager)getSystemService(
                    WINDOW_SERVICE
                );

            screenHeight = wm.getMaximumWindowMetrics()
                .getBounds().height();

        } else {
            android.util.DisplayMetrics dm =
                new android.util.DisplayMetrics();

            WindowManager wm =
                (WindowManager)getSystemService(
                    WINDOW_SERVICE
                );

            wm.getDefaultDisplay().getRealMetrics(dm);
            screenHeight = dm.heightPixels;
        }

        int totalHeight = Math.round(
            screenHeight * (landscape ? 0.48f : 0.36f)
        );

        int keyboardHeight = Math.round(
            totalHeight * 0.73f
        );

        int upperHeight =
            totalHeight - keyboardHeight - dp(2);

        int searchHeight = Math.round(
            upperHeight * 0.36f
        );

        int statusHeight = dp(12);

        int resultHeight = Math.max(
            dp(24),
            upperHeight - searchHeight - statusHeight
        );

        LinearLayout top =
            new LinearLayout(this);

        search = tile("問題を検索", KEY, 16);

        search.setGravity(
            Gravity.LEFT | Gravity.CENTER_VERTICAL
        );

        search.setPadding(dp(8), 0, dp(5), 0);
        search.setSingleLine(true);

        top.addView(
            search,
            new LinearLayout.LayoutParams(
                0, searchHeight, 1
            )
        );

        TextView clear =
            tile("×", FUNC, 22);

        LinearLayout.LayoutParams cp =
            new LinearLayout.LayoutParams(
                dp(40), searchHeight
            );

        cp.leftMargin = dp(2);
        top.addView(clear, cp);

        clear.setOnClickListener(v -> {
            query = "";
            cursor = 0;
            refreshNow();
        });

        root.addView(top);

        status = tile("", BG, 10);

        root.addView(
            status,
            new LinearLayout.LayoutParams(
                -1, statusHeight
            )
        );

        resultList = new ListView(this);

        resultList.setDivider(
            new android.graphics.drawable.ColorDrawable(BG)
        );

        resultList.setDividerHeight(dp(2));

        resultList.setOverScrollMode(
            View.OVER_SCROLL_NEVER
        );

        resultList.setCacheColorHint(0);

        adapter = new ResultAdapter();
        resultList.setAdapter(adapter);

        resultList.setOnItemClickListener(
            (parent, view, position, id) -> {
                if (position < matches.size())
                    sendAnswer(matches.get(position).a);
            }
        );

        root.addView(
            resultList,
            new LinearLayout.LayoutParams(
                -1, resultHeight
            )
        );

        keys = new LinearLayout(this);
        keys.setOrientation(LinearLayout.VERTICAL);

        root.addView(
            keys,
            new LinearLayout.LayoutParams(
                -1, keyboardHeight
            )
        );

        drawKeys();
        load();
        render();

        return root;
    }

    private class ResultAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return matches.size();
        }

        @Override
        public Object getItem(int p) {
            return matches.get(p);
        }

        @Override
        public long getItemId(int p) {
            return p;
        }

        @Override
        public View getView(
            int p, View old, ViewGroup parent
        ) {
            LinearLayout row;

            if (old == null) {

                row = new LinearLayout(QuizIme.this);

                row.setOrientation(
                    LinearLayout.VERTICAL
                );

                row.setPadding(
                    dp(8), dp(3), dp(8), dp(3)
                );

                row.setBackground(bg(KEY));

                TextView q =
                    new TextView(QuizIme.this);

                q.setTextSize(11);
                q.setTextColor(INK);

                TextView a =
                    new TextView(QuizIme.this);

                a.setTextSize(17);
                a.setTextColor(0xff704d91);

                row.addView(q);
                row.addView(a);

            } else {
                row = (LinearLayout)old;
            }

            Entry e = matches.get(p);

            ((TextView)row.getChildAt(0))
                .setText(e.q);

            ((TextView)row.getChildAt(1))
                .setText(e.a);

            return row;
        }
    }

    private void showQuery() {
        if (search == null) return;

        cursor = Math.max(
            0, Math.min(cursor, query.length())
        );

        if (query.isEmpty()) {
            search.setText("問題を検索");
            return;
        }

        String text =
            query.substring(0, cursor)
            + "│"
            + query.substring(cursor);

        SpannableString sp =
            new SpannableString(text);

        sp.setSpan(
            new ForegroundColorSpan(0xffaa78c8),
            cursor,
            cursor + 1,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        );

        search.setText(sp);
    }

    private void insert(String s) {

        query =
            query.substring(0, cursor)
            + s
            + query.substring(cursor);

        cursor += s.length();

        updateSearch();
    }

    private void updateSearch() {

        showQuery();

        matches.clear();

        if (adapter != null)
            adapter.notifyDataSetChanged();

        handler.removeCallbacks(searchTask);
        handler.postDelayed(searchTask, 25);
    }

    private void refreshNow() {
        handler.removeCallbacks(searchTask);
        render();
    }

    private void render() {

        if (search == null || adapter == null)
            return;

        showQuery();
        matches.clear();

        if (data == null) {

            status.setText(
                loading
                ? "読み込み中"
                : "データ読込失敗"
            );

            adapter.notifyDataSetChanged();
            return;
        }

        if (query.trim().isEmpty()) {

            status.setText(
                data.size() + "問収録"
            );

            adapter.notifyDataSetChanged();
            return;
        }

        String[] terms =
            query.trim().split("\\s+");

        for (int i = 0; i < terms.length; i++)
            terms[i] = norm(terms[i]);

        for (Entry e : data) {

            boolean ok = true;

            for (String term : terms) {

                if (
                    !e.normal.contains(term)
                    && !e.reading.contains(term)
                ) {
                    ok = false;
                    break;
                }
            }

            if (ok) matches.add(e);
        }

        status.setText(matches.size() + "件");

        adapter.notifyDataSetChanged();
        resultList.setSelection(0);
    }

    private void sendAnswer(String answer) {

        InputConnection c =
            getCurrentInputConnection();

        if (c == null) return;

        if (!c.commitText(answer, 1)) {
            status.setText("回答入力失敗");
            return;
        }

        query = "";
        cursor = 0;
        refreshNow();

        EditorInfo info =
            getCurrentInputEditorInfo();

        boolean sent = false;

        if (
            info != null &&
            (info.imeOptions &
                EditorInfo.IME_MASK_ACTION)
                == EditorInfo.IME_ACTION_SEND
        ) {
            sent = c.performEditorAction(
                EditorInfo.IME_ACTION_SEND
            );
        }

        if (!sent)
            status.setText("回答入力済み");
    }

    private void sendCurrent() {

        InputConnection c =
            getCurrentInputConnection();

        if (c == null) return;

        EditorInfo info =
            getCurrentInputEditorInfo();

        if (
            info != null &&
            (info.imeOptions &
                EditorInfo.IME_MASK_ACTION)
                == EditorInfo.IME_ACTION_SEND
        ) {
            if (c.performEditorAction(
                EditorInfo.IME_ACTION_SEND
            )) return;
        }

        status.setText("ゲーム側の送信ボタンを押してください");
    }

    private void deleteOne() {

        if (!query.isEmpty()) {

            if (cursor > 0) {

                int previous =
                    query.offsetByCodePoints(
                        cursor, -1
                    );

                query =
                    query.substring(0, previous)
                    + query.substring(cursor);

                cursor = previous;
                updateSearch();
            }

            return;
        }

        InputConnection c =
            getCurrentInputConnection();

        if (c == null) return;

        CharSequence selected =
            c.getSelectedText(0);

        if (
            selected != null &&
            selected.length() > 0
        ) {
            c.commitText("", 1);
            return;
        }

        boolean deleted =
            c.deleteSurroundingTextInCodePoints(
                1, 0
            );

        if (!deleted)
            deleted =
                c.deleteSurroundingText(1, 0);

        if (!deleted) {

            c.sendKeyEvent(
                new KeyEvent(
                    KeyEvent.ACTION_DOWN,
                    KeyEvent.KEYCODE_DEL
                )
            );

            c.sendKeyEvent(
                new KeyEvent(
                    KeyEvent.ACTION_UP,
                    KeyEvent.KEYCODE_DEL
                )
            );
        }
    }

    private void clearAll() {

        query = "";
        cursor = 0;

        InputConnection c =
            getCurrentInputConnection();

        if (c != null) {

            boolean cleared = false;

            ExtractedText text =
                c.getExtractedText(
                    new ExtractedTextRequest(), 0
                );

            if (
                text != null &&
                text.text != null &&
                text.startOffset == 0 &&
                text.partialStartOffset < 0
            ) {
                if (c.setSelection(
                    0, text.text.length()
                )) {
                    cleared = c.commitText("", 1);
                }
            }

            if (!cleared) {
                if (c.performContextMenuAction(
                    android.R.id.selectAll
                )) {
                    cleared = c.commitText("", 1);
                }
            }

            if (!cleared) {

                CharSequence before =
                    c.getTextBeforeCursor(4096, 0);

                CharSequence after =
                    c.getTextAfterCursor(4096, 0);

                c.deleteSurroundingText(
                    before == null ? 0 : before.length(),
                    after == null ? 0 : after.length()
                );
            }
        }

        refreshNow();
    }

    private void stopDelete() {
        deleting = false;
        handler.removeCallbacks(repeatDelete);
    }

    private void drawKeys() {

        keys.removeAllViews();

        String[][] layout = {
            {"全消去","あいうえお","かきくけこ","さしすせそ","⌫"},
            {"←","たちつてと","なにぬねの","はひふへほ","→"},
            {"ー","まみむめも","や ゆ よ","らりるれろ","空白"},
            {"切替","゛゜小","わをんー ","、。？！…","送信"}
        };

        for (int row = 0; row < 4; row++) {

            LinearLayout line =
                new LinearLayout(this);

            line.setOrientation(
                LinearLayout.HORIZONTAL
            );

            keys.addView(
                line,
                new LinearLayout.LayoutParams(
                    -1, 0, 1
                )
            );

            for (int col = 0; col < 5; col++) {

                String s = layout[row][col];

                boolean flick = s.length() == 5;

                boolean middle =
                    col >= 1 && col <= 3;

                int color = middle ? KEY : FUNC;

                String label = flick
                    ? s.substring(0, 1) : s;

                if (s.equals("、。？！…"))
                    label = "？\n、。！";

                if (s.equals("゛゜小"))
                    label = "゛゜\n小";

                float size = flick ? 23 : 14;

                if (
                    s.equals("←") ||
                    s.equals("→") ||
                    s.equals("⌫")
                ) size = 23;

                if (s.equals("゛゜小") ||
                    s.equals("、。？！…"))
                    size = 16;

                TextView t = tile(
                    label, color, size
                );

                LinearLayout.LayoutParams p =
                    new LinearLayout.LayoutParams(
                        0, -1, 1
                    );

                p.setMargins(
                    dp(2), dp(2),
                    dp(2), dp(2)
                );

                line.addView(t, p);

                if (s.equals("⌫")) {

                    t.setOnTouchListener((v, e) -> {

                        switch (e.getActionMasked()) {

                            case MotionEvent.ACTION_DOWN:

                                stopDelete();
                                deleting = true;

                                t.setBackground(bg(PRESS));
                                deleteOne();

                                handler.postDelayed(
                                    repeatDelete, 300
                                );

                                return true;

                            case MotionEvent.ACTION_UP:
                            case MotionEvent.ACTION_CANCEL:

                                stopDelete();
                                t.setBackground(bg(color));

                                return true;
                        }

                        return true;
                    });

                } else if (flick) {

                    bindFlick(t, s, label, color);

                } else {

                    t.setOnTouchListener((v, e) -> {

                        switch (e.getActionMasked()) {

                            case MotionEvent.ACTION_DOWN:

                                t.setBackground(bg(PRESS));
                                return true;

                            case MotionEvent.ACTION_UP:

                                t.setBackground(bg(color));
                                v.performClick();
                                return true;

                            case MotionEvent.ACTION_CANCEL:

                                t.setBackground(bg(color));
                                return true;
                        }

                        return true;
                    });

                    t.setOnClickListener(
                        v -> function(s)
                    );
                }
            }
        }
    }

    private void bindFlick(
        TextView t,
        String chars,
        String label,
        int color
    ) {

        t.setOnTouchListener(
            new View.OnTouchListener() {

            float x, y;
            int selected = 0;

            int direction(float px, float py) {

                float dx = px - x;
                float dy = py - y;

                if (
                    Math.max(
                        Math.abs(dx),
                        Math.abs(dy)
                    ) < dp(8)
                ) return 0;

                if (
                    Math.abs(dx) > Math.abs(dy)
                ) return dx < 0 ? 1 : 3;

                return dy < 0 ? 2 : 4;
            }

            @Override
            public boolean onTouch(
                View v, MotionEvent e
            ) {

                switch (e.getActionMasked()) {

                    case MotionEvent.ACTION_DOWN:

                        x = e.getRawX();
                        y = e.getRawY();
                        selected = 0;

                        t.setBackground(bg(PRESS));
                        return true;

                    case MotionEvent.ACTION_MOVE:

                        int d = direction(
                            e.getRawX(),
                            e.getRawY()
                        );

                        if (d != 0)
                            selected = d;

                        char preview =
                            chars.charAt(selected);

                        if (preview != ' ')
                            t.setText(
                                String.valueOf(preview)
                            );

                        return true;

                    case MotionEvent.ACTION_UP:

                        int last = direction(
                            e.getRawX(),
                            e.getRawY()
                        );

                        if (last != 0)
                            selected = last;

                        char ch =
                            chars.charAt(selected);

                        if (ch != ' ')
                            insert(String.valueOf(ch));

                        t.setText(label);
                        t.setBackground(bg(color));

                        return true;

                    case MotionEvent.ACTION_CANCEL:

                        t.setText(label);
                        t.setBackground(bg(color));

                        return true;
                }

                return true;
            }
        }); 
    }

    private void function(String s) {

        switch (s) {

            case "全消去":
                clearAll();
                return;

            case "←":

                if (cursor > 0) {
                    cursor =
                        query.offsetByCodePoints(
                            cursor, -1
                        );
                }

                showQuery();
                return;

            case "→":

                if (cursor < query.length()) {
                    cursor =
                        query.offsetByCodePoints(
                            cursor, 1
                        );
                }

                showQuery();
                return;

            case "空白":
                insert(" ");
                return;

            case "ー":
                insert("ー");
                return;

            case "切替":

                InputMethodManager imm =
                    (InputMethodManager)
                    getSystemService(
                        INPUT_METHOD_SERVICE
                    );

                if (imm != null)
                    imm.showInputMethodPicker();

                return;

            case "送信":
                sendCurrent();
                return;

            case "゛゜小":
                changeKana();
                return;

            default:
                insert(s);
        }
    }

    private void changeKana() {

        if (cursor == 0) return;

        String[] groups = {
            "かが","きぎ","くぐ","けげ","こご",
            "さざ","しじ","すず","せぜ","そぞ",
            "ただ","ちぢ","つづっ","てで","とど",
            "はばぱ","ひびぴ","ふぶぷ","へべぺ","ほぼぽ",
            "あぁ","いぃ","うぅゔ","えぇ","おぉ",
            "やゃ","ゆゅ","よょ","わゎ"
        };

        char last = query.charAt(cursor - 1);

        for (String g : groups) {

            int i = g.indexOf(last);

            if (i >= 0) {

                query =
                    query.substring(0, cursor - 1)
                    + g.charAt((i + 1) % g.length())
                    + query.substring(cursor);

                updateSearch();
                return;
            }
        }
    }

    @Override
    public void onStartInputView(
        EditorInfo info, boolean restarting
    ) {
        super.onStartInputView(info, restarting);

        if (!restarting) {
            query = "";
            cursor = 0;
        }

        refreshNow();
    }

    @Override
    public void onFinishInputView(
        boolean finishingInput
    ) {
        stopDelete();
        handler.removeCallbacks(searchTask);
        super.onFinishInputView(finishingInput);
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        stopDelete();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
