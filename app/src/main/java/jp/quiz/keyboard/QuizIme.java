package jp.quiz.keyboard;

import android.inputmethodservice.InputMethodService;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.content.res.Configuration;
import org.json.*;
import java.util.*;
import java.text.Normalizer;
import com.atilika.kuromoji.ipadic.Tokenizer;

public class QuizIme extends InputMethodService {

    private static final int BG = 0xff252529;
    private static final int KEY = 0xff56565d;
    private static final int FUNC = 0xff414147;
    private static final int PRESS = 0xff80758d;
    private static final int WHITE = 0xffeeeeee;

    private String query = "";
    private boolean loading = false;
    private boolean deleting = false;
    private boolean destroyed = false;

    private LinearLayout root;
    private LinearLayout keys;
    private TextView search;
    private TextView status;
    private ListView resultList;

    private volatile ArrayList<Entry> data;
    private final ArrayList<Entry> matches =
        new ArrayList<>();

    private ResultAdapter adapter;

    private final Handler handler =
        new Handler(Looper.getMainLooper());

    private static class Entry {
        String q;
        String a;
        String normal;
        String reading;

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
                handler.postDelayed(this, 55);
            }
        };

    private int dp(float n) {
        return Math.round(
            n * getResources()
            .getDisplayMetrics().density
        );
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
                || c == 'ー') {
                b.append(c);
            }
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
                Tokenizer tokenizer = new Tokenizer();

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
                    String text = q + " " + a;

                    StringBuilder reading =
                        new StringBuilder();

                    for (
                        com.atilika.kuromoji.ipadic.Token t :
                        tokenizer.tokenize(text)
                    ) {
                        String r = t.getReading();

                        reading.append(
                            r == null || r.equals("*")
                            ? t.getSurface() : r
                        );
                    }

                    list.add(new Entry(
                        q,
                        a,
                        norm(text),
                        norm(reading.toString())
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
        d.setCornerRadius(dp(4));

        return d;
    }

    private TextView tile(
        String label, int color, float size
    ) {
        TextView t = new TextView(this);

        t.setText(label);
        t.setTextColor(WHITE);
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

        root.setPadding(
            dp(2), dp(2), dp(2), dp(2)
        );

        LinearLayout top =
            new LinearLayout(this);

        search = tile(
            "問題を検索", 0xff39393f, 17
        );

        search.setGravity(
            Gravity.CENTER_VERTICAL | Gravity.LEFT
        );

        search.setPadding(dp(10), 0, dp(5), 0);
        search.setSingleLine(true);

        top.addView(
            search,
            new LinearLayout.LayoutParams(
                0, dp(32), 1
            )
        );

        TextView clear =
            tile("×", FUNC, 22);

        LinearLayout.LayoutParams clearParams =
            new LinearLayout.LayoutParams(
                dp(42), dp(32)
            );

        clearParams.leftMargin = dp(2);
        top.addView(clear, clearParams);

        clear.setOnClickListener(v -> {
            query = "";
            refreshNow();
        });

        root.addView(top);

        status = tile("", BG, 10);

        root.addView(
            status,
            new LinearLayout.LayoutParams(
                -1, dp(15)
            )
        );

        resultList = new ListView(this);

        resultList.setDivider(
            new android.graphics.drawable.ColorDrawable(BG)
        );

        resultList.setDividerHeight(dp(2));
        resultList.setCacheColorHint(Color.TRANSPARENT);
        resultList.setBackgroundColor(BG);
        resultList.setOverScrollMode(
            View.OVER_SCROLL_NEVER
        );

        adapter = new ResultAdapter();
        resultList.setAdapter(adapter);

        resultList.setOnItemClickListener(
            (parent, view, position, id) -> {
                if (position < matches.size())
                    sendAnswer(matches.get(position).a);
            }
        );

        boolean landscape =
            getResources().getConfiguration()
            .orientation ==
            Configuration.ORIENTATION_LANDSCAPE;

        int resultHeight =
            landscape ? dp(54) : dp(100);

        root.addView(
            resultList,
            new LinearLayout.LayoutParams(
                -1, resultHeight
            )
        );

        keys = new LinearLayout(this);
        keys.setOrientation(LinearLayout.VERTICAL);

        root.addView(keys);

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
        public Object getItem(int position) {
            return matches.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(
            int position,
            View convertView,
            android.view.ViewGroup parent
        ) {
            LinearLayout row;

            if (convertView == null) {

                row = new LinearLayout(QuizIme.this);
                row.setOrientation(
                    LinearLayout.VERTICAL
                );

                row.setPadding(
                    dp(8), dp(4), dp(8), dp(4)
                );

                row.setBackground(
                    bg(0xff36363d)
                );

                TextView question =
                    new TextView(QuizIme.this);

                question.setTextColor(0xffc9c9d0);
                question.setTextSize(11);

                TextView answer =
                    new TextView(QuizIme.this);

                answer.setTextColor(0xffe6d5fa);
                answer.setTextSize(17);

                row.addView(question);
                row.addView(answer);

            } else {
                row = (LinearLayout) convertView;
            }

            Entry e = matches.get(position);

            ((TextView)row.getChildAt(0))
                .setText(e.q);

            ((TextView)row.getChildAt(1))
                .setText(e.a);

            return row;
        }
    }

    private void updateSearch() {
        if (search == null) return;

        search.setText(
            query.isEmpty()
            ? "問題を検索" : query
        );

        matches.clear();

        if (adapter != null)
            adapter.notifyDataSetChanged();

        handler.removeCallbacks(searchTask);
        handler.postDelayed(searchTask, 35);
    }

    private void refreshNow() {
        handler.removeCallbacks(searchTask);
        render();
    }

    private void render() {
        if (search == null || adapter == null)
            return;

        search.setText(
            query.isEmpty()
            ? "問題を検索" : query
        );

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
                    !e.normal.contains(term) &&
                    !e.reading.contains(term)
                ) {
                    ok = false;
                    break;
                }
            }

            if (ok)
                matches.add(e);
        }

        status.setText(
            matches.size() + "件"
        );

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

        boolean sent =
            c.performEditorAction(
                EditorInfo.IME_ACTION_SEND
            );

        if (!sent)
            status.setText(
                "ゲーム側の送信ボタンを押してください"
            );
    }

    private void deleteOne() {

        if (!query.isEmpty()) {

            query = query.substring(
                0,
                query.offsetByCodePoints(
                    query.length(), -1
                )
            );

            updateSearch();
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

                if (
                    c.setSelection(
                        0, text.text.length()
                    )
                ) {
                    cleared = c.commitText("", 1);
                }
            }

            if (!cleared) {

                if (
                    c.performContextMenuAction(
                        android.R.id.selectAll
                    )
                ) {
                    cleared = c.commitText("", 1);
                }
            }

            if (!cleared) {

                CharSequence before =
                    c.getTextBeforeCursor(4096, 0);

                CharSequence after =
                    c.getTextAfterCursor(4096, 0);

                int left =
                    before == null ? 0 : before.length();

                int right =
                    after == null ? 0 : after.length();

                c.deleteSurroundingText(
                    left, right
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
            {"検索","たちつてと","なにぬねの","はひふへほ","空白"},
            {"ー","まみむめも","や ゆ よ","らりるれろ","回答"},
            {"切替","゛゜小","わをんー ","、。？！…","送信"}
        };

        boolean landscape =
            getResources().getConfiguration()
            .orientation ==
            Configuration.ORIENTATION_LANDSCAPE;

        int screenHeight =
            getResources().getDisplayMetrics()
            .heightPixels;

        int keyHeight = Math.max(
            dp(26),
            Math.min(
                dp(landscape ? 38 : 78),
                Math.round(screenHeight * 0.36f / 4)
                    - dp(2)
            )
        );

        for (String[] row : layout) {

            LinearLayout line =
                new LinearLayout(this);

            line.setOrientation(
                LinearLayout.HORIZONTAL
            );

            for (String s : row) {

                boolean flick = s.length() == 5;

                String label = flick
                    ? s.substring(0, 1) : s;

                if (s.equals("切替"))
                    label = "切替";

                int color = flick ? KEY : FUNC;

                TextView t = tile(
                    label,
                    color,
                    flick ? 22 :
                    s.equals("⌫") ? 22 : 13
                );

                LinearLayout.LayoutParams p =
                    new LinearLayout.LayoutParams(
                        0, keyHeight, 1
                    );

                p.setMargins(
                    dp(1), dp(1),
                    dp(1), dp(1)
                );

                line.addView(t, p);

                if (s.equals("⌫")) {

                    t.setOnTouchListener((v, event) -> {

                        switch (
                            event.getActionMasked()
                        ) {

                            case MotionEvent.ACTION_DOWN:

                                stopDelete();
                                deleting = true;

                                t.setBackground(
                                    bg(PRESS)
                                );

                                deleteOne();

                                handler.postDelayed(
                                    repeatDelete, 300
                                );

                                return true;

                            case MotionEvent.ACTION_UP:
                            case MotionEvent.ACTION_CANCEL:

                                stopDelete();

                                t.setBackground(
                                    bg(FUNC)
                                );

                                return true;
                        }

                        return true;
                    });

                } else if (flick) {

                    bindFlick(t, s);

                } else {

                    t.setOnTouchListener(
                        (v, event) -> {

                        switch (
                            event.getActionMasked()
                        ) {

                            case MotionEvent.ACTION_DOWN:

                                t.setBackground(
                                    bg(PRESS)
                                );

                                return true;

                            case MotionEvent.ACTION_UP:

                                t.setBackground(
                                    bg(FUNC)
                                );

                                v.performClick();
                                return true;

                            case MotionEvent.ACTION_CANCEL:

                                t.setBackground(
                                    bg(FUNC)
                                );

                                return true;
                        }

                        return true;
                    });

                    t.setOnClickListener(
                        v -> function(s)
                    );
                }
            }

            keys.addView(line);
        }
    }

    private void bindFlick(
        TextView t, String chars
    ) {

        t.setOnTouchListener(
            new View.OnTouchListener() {

            float startX;
            float startY;

            int direction(float x, float y) {

                float dx = x - startX;
                float dy = y - startY;

                if (
                    Math.max(
                        Math.abs(dx),
                        Math.abs(dy)
                    ) < dp(8)
                ) return 0;

                if (
                    Math.abs(dx) > Math.abs(dy)
                ) {
                    return dx < 0 ? 1 : 3;
                }

                return dy < 0 ? 2 : 4;
            }

            @Override
            public boolean onTouch(
                View v, MotionEvent e
            ) {

                switch (e.getActionMasked()) {

                    case MotionEvent.ACTION_DOWN:

                        startX = e.getRawX();
                        startY = e.getRawY();

                        t.setBackground(
                            bg(PRESS)
                        );

                        return true;

                    case MotionEvent.ACTION_MOVE:

                        int i = direction(
                            e.getRawX(),
                            e.getRawY()
                        );

                        char preview =
                            chars.charAt(i);

                        if (preview != ' ')
                            t.setText(
                                String.valueOf(preview)
                            );

                        return true;

                    case MotionEvent.ACTION_UP:

                        int index = direction(
                            e.getRawX(),
                            e.getRawY()
                        );

                        char ch =
                            chars.charAt(index);

                        if (ch != ' ') {
                            query += ch;
                            updateSearch();
                        }

                        t.setText(
                            chars.substring(0, 1)
                        );

                        t.setBackground(
                            bg(KEY)
                        );

                        return true;

                    case MotionEvent.ACTION_CANCEL:

                        t.setText(
                            chars.substring(0, 1)
                        );

                        t.setBackground(
                            bg(KEY)
                        );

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

            case "空白":
                query += " ";
                break;

            case "ー":
                query += "ー";
                break;

            case "検索":
                refreshNow();
                return;

            case "回答":

                refreshNow();

                if (!matches.isEmpty())
                    sendAnswer(matches.get(0).a);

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
                break;

            default:
                query += s;
        }

        updateSearch();
    }

    private void changeKana() {

        if (query.isEmpty()) return;

        String[] groups = {
            "かが","きぎ","くぐ","けげ","こご",
            "さざ","しじ","すず","せぜ","そぞ",
            "ただ","ちぢ","つづっ","てで","とど",
            "はばぱ","ひびぴ","ふぶぷ","へべぺ","ほぼぽ",
            "あぁ","いぃ","うぅゔ","えぇ","おぉ",
            "やゃ","ゆゅ","よょ","わゎ"
        };

        char last =
            query.charAt(query.length() - 1);

        for (String g : groups) {

            int i = g.indexOf(last);

            if (i >= 0) {

                query = query.substring(
                    0, query.length() - 1
                ) + g.charAt(
                    (i + 1) % g.length()
                );

                return;
            }
        }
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
