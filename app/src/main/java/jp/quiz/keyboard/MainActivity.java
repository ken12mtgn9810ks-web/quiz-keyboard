package jp.quiz.keyboard;

import android.app.*;
import android.os.*;
import android.content.*;
import android.provider.Settings;
import android.view.inputmethod.*;
import android.widget.*;

public class MainActivity extends Activity {
    public void onCreate(Bundle b) {
        super.onCreate(b);

        LinearLayout l = new LinearLayout(this);
        l.setOrientation(1);
        l.setPadding(24,40,24,24);
        setContentView(l);

        TextView t = new TextView(this);
        t.setText("クイズ伝説\n303問収録\n① キーボードを有効化\n② キーボードを選択\n③ ゲームのチャットで検索");
        t.setTextSize(22);
        l.addView(t);

        Button a = new Button(this);
        a.setText("有効化");
        a.setOnClickListener(v ->
            startActivity(new Intent(
                Settings.ACTION_INPUT_METHOD_SETTINGS)));
        l.addView(a);

        Button c = new Button(this);
        c.setText("キーボード選択");
        c.setOnClickListener(v ->
            ((InputMethodManager)getSystemService(
                INPUT_METHOD_SERVICE)).showInputMethodPicker());
        l.addView(c);
    }
}
