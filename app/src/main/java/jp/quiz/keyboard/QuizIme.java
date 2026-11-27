package jp.quiz.keyboard;

import android.inputmethodservice.InputMethodService;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import org.json.*;
import java.util.*;
import java.text.Normalizer;
import com.atilika.kuromoji.ipadic.Tokenizer;

public class QuizIme extends InputMethodService {
    String query = "";
    boolean numbers = false;
    LinearLayout root, results, keys;
    TextView search, status;
    volatile ArrayList<String[]> data;
    boolean loading = false;
    int ink = 0xff594369;

    int dp(float n) {
        return (int)(n * getResources().getDisplayMetrics().density + .5f);
    }

    String norm(String s) {
        s = Normalizer.normalize(s, Normalizer.Form.NFKC)
            .toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c >= 0x30a1 && c <= 0x30f6) c -= 96;
            if (Character.isLetterOrDigit(c) || c == 'ー')
                b.append(c);
        }
        return b.toString();
    }

    byte[] readAsset() throws Exception {
        try (
            java.io.InputStream in = getAssets().open("quiz.json");
            java.io.ByteArrayOutputStream out =
                new java.io.ByteArrayOutputStream()
        ) {
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) != -1)
                out.write(b, 0, n);
            return out.toByteArray();
        }
    }

    void load() {
        if (loading || data != null) return;
        loading = true;

        new Thread(() -> {
            try {
                Tokenizer tok = new Tokenizer();
                JSONArray arr = new JSONArray(
                    new String(readAsset(),
                    java.nio.charset.StandardCharsets.UTF_8)
                );

                ArrayList<String[]> list = new ArrayList<>();

                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    String q = o.getString("q");
                    String a = o.getString("a");
                    String s = q + " " + a;
                    StringBuilder r = new StringBuilder();

                    for (com.atilika.kuromoji.ipadic.Token t :
                        tok.tokenize(s)) {
                        String y = t.getReading();
                        r.append(y == null || y.equals("*")
                            ? t.getSurface() : y);
                    }

                    list.add(new String[]{
                        q, a, norm(s), norm(r.toString())
                    });
                }

                data = list;
                new Handler(getMainLooper()).post(() -> render());

            } catch (Exception e) {
                new Handler(getMainLooper()).post(() -> {
                    if (status != null)
                        status.setText("データ読込失敗");
                });
            } finally {
                loading = false;
            }
        }).start();
    }

    GradientDrawable bg(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(8));
        return d;
    }

    TextView tile(String s, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(ink);
        t.setTextSize(17);
        t.setGravity(Gravity.CENTER);
        t.setBackground(bg(color));
        return t;
    }

    @Override
    public View onCreateInputView() {
        root = new LinearLayout(this);
        root.setOrientation(1);
        root.setPadding(dp(5), dp(4), dp(5), dp(4));
        root.setBackgroundColor(0xffeee6f5);

        LinearLayout top = new LinearLayout(this);

        search = tile("問題を検索", -1);
        top.addView(search,
            new LinearLayout.LayoutParams(0, dp(38), 1));

        TextView clear = tile("×", 0xffe6cde4);
        top.addView(clear,
            new LinearLayout.LayoutParams(dp(45), dp(38)));

        clear.setOnClickListener(v -> {
            query = "";
            render();
        });

        root.addView(top);

        status = tile("", 0xffeee6f5);
        status.setTextSize(11);
        root.addView(status,
            new LinearLayout.LayoutParams(-1, dp(18)));

        ScrollView sc = new ScrollView(this);
        results = new LinearLayout(this);
        results.setOrientation(1);
        sc.addView(results);

        root.addView(sc,
            new LinearLayout.LayoutParams(-1, dp(110)));

        keys = new LinearLayout(this);
        keys.setOrientation(1);
        root.addView(keys);

        drawKeys();
        load();
        render();

        return root;
    }

    void render() {
        if (search == null) return;

        search.setText(query.isEmpty()
            ? "問題を検索" : query);

        results.removeAllViews();

        if (data == null) {
            status.setText("読み込み中");
            return;
        }

        if (query.trim().isEmpty()) {
            status.setText(data.size() + "問収録");
            return;
        }

        int count = 0;

        for (String[] x : data) {
            boolean ok = true;

            for (String term : query.trim().split("\\s+")) {
                String n = norm(term);

                if (!x[2].contains(n) &&
                    !x[3].contains(n)) {
                    ok = false;
                    break;
                }
            }

            if (!ok) continue;
            count++;

            TextView t = tile(x[0] + "\n▶ " + x[1], -1);
            t.setTextSize(14);
            t.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
            t.setPadding(dp(8), dp(5), dp(8), dp(5));

            LinearLayout.LayoutParams p =
                new LinearLayout.LayoutParams(-1, -2);

            p.bottomMargin = dp(3);
            results.addView(t, p);
            t.setOnClickListener(v -> send(x[1]));
        }

        status.setText(count + "件・回答をタップして送信");
    }

    void send(String a) {
        InputConnection c = getCurrentInputConnection();
        if (c == null) return;
        if (!c.commitText(a, 1)) return;

        EditorInfo e = getCurrentInputEditorInfo();
        boolean sent = false;

        if (e != null &&
            (e.imeOptions & EditorInfo.IME_MASK_ACTION)
                == EditorInfo.IME_ACTION_SEND) {
            sent = c.performEditorAction(
                EditorInfo.IME_ACTION_SEND);
        }

        query = "";
        render();

        if (!sent)
            status.setText("回答入力済み：送信ボタンを押してください");
    }

    void drawKeys() {
        keys.removeAllViews();

        String[][] rows = numbers
            ? new String[][]{
                {"1","2","3","⌫"},
                {"4","5","6","空白"},
                {"7","8","9","かな"},
                {"切替","0","ー","全消去"}
            }
            : new String[][]{
                {"あいうえお","かきくけこ","さしすせそ","⌫"},
                {"たちつてと","なにぬねの","はひふへほ","空白"},
                {"まみむめも","や ゆ よ","らりるれろ","数字"},
                {"切替","゛゜小","わをんー ","全消去"}
            };

        for (String[] row : rows) {
            LinearLayout line = new LinearLayout(this);

            for (String s : row) {
                boolean flick = !numbers && s.length() == 5;

                TextView t = tile(
                    flick ? s.substring(0, 1) : s,
                    flick ? -1 : 0xffdfcfe9
                );

                LinearLayout.LayoutParams p =
                    new LinearLayout.LayoutParams(0, dp(43), 1);

                p.setMargins(dp(2), dp(2), dp(2), dp(2));
                line.addView(t, p);

                if (flick) {
                    t.setOnTouchListener(new View.OnTouchListener() {
                        float x, y;

                        public boolean onTouch(View v, MotionEvent e) {
                            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                                x = e.getX();
                                y = e.getY();
                                return true;
                            }

                            if (e.getAction() == MotionEvent.ACTION_UP) {
                                float dx = e.getX() - x;
                                float dy = e.getY() - y;

                                int i = Math.max(
                                    Math.abs(dx), Math.abs(dy)
                                ) < dp(14) ? 0 :
                                    Math.abs(dx) > Math.abs(dy)
                                    ? (dx < 0 ? 1 : 3)
                                    : (dy < 0 ? 2 : 4);

                                char ch = s.charAt(i);

                                if (ch != ' ') query += ch;
                                render();
                                return true;
                            }

                            return true;
                        }
                    });

                } else {
                    t.setOnClickListener(v -> {
                        switch (s) {
                            case "⌫":
                                if (!query.isEmpty())
                                    query = query.substring(
                                        0, query.length() - 1);
                                break;

                            case "空白":
                                query += " ";
                                break;

                            case "全消去":
                                query = "";
                                break;

                            case "数字":
                            case "かな":
                                numbers = !numbers;
                                drawKeys();
                                break;

                            case "切替":
                                ((InputMethodManager)getSystemService(
                                    INPUT_METHOD_SERVICE))
                                    .showInputMethodPicker();
                                break;

                            case "゛゜小":
                                changeKana();
                                break;

                            default:
                                query += s;
                        }

                        render();
                    });
                }
            }

            keys.addView(line);
        }
    }

    void changeKana() {
        if (query.isEmpty()) return;

        String[] groups = {
            "かが","きぎ","くぐ","けげ","こご",
            "さざ","しじ","すず","せぜ","そぞ",
            "ただ","ちぢ","つづっ","てで","とど",
            "はばぱ","ひびぴ","ふぶぷ","へべぺ","ほぼぽ",
            "あぁ","いぃ","うぅゔ","えぇ","おぉ",
            "やゃ","ゆゅ","よょ","わゎ"
        };

        char last = query.charAt(query.length() - 1);

        for (String g : groups) {
            int i = g.indexOf(last);

            if (i >= 0) {
                query = query.substring(0, query.length() - 1)
                    + g.charAt((i + 1) % g.length());
                break;
            }
        }
    }
}
