package codes.herald.android;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Fabrique de vues : cartes, textes, pastilles, barres, aux couleurs de Herald. */
final class V {
    private V() {}

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    static int color(Context c, int res) {
        return c.getColor(res);
    }

    // --- Tablette / téléphone ------------------------------------------------

    /** Tablette (plus petit côté ≥ 600 dp) : mise en page à plusieurs volets. */
    static boolean isTablet(Context c) {
        return c.getResources().getConfiguration().smallestScreenWidthDp >= 600;
    }

    /** Largeur actuelle de la fenêtre en dp (change avec la rotation). */
    static int widthDp(Context c) {
        return c.getResources().getConfiguration().screenWidthDp;
    }

    /** Deux volets côte à côte : tablette assez large (paysage, ou portrait ≥ 720 dp). */
    static boolean twoPane(Context c) {
        return isTablet(c) && widthDp(c) >= 720;
    }

    /** Centre `child` et limite sa largeur à `maxDp` (lecture confortable sur grand écran). */
    static FrameLayout centered(Context c, View child, int maxDp) {
        FrameLayout f = new FrameLayout(c) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                int max = dp(c, maxDp);
                int w = MeasureSpec.getSize(widthSpec);
                if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED && w > max) {
                    int side = (w - max) / 2;
                    setPadding(side, 0, side, 0);
                } else {
                    setPadding(0, 0, 0, 0);
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        f.addView(child, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return f;
    }

    /** Colonnes de la grille des projets : 1 sur téléphone, 2 ou 3 sur tablette. */
    static int gridColumns(Context c) {
        if (!isTablet(c)) return 1;
        return widthDp(c) >= 1100 ? 3 : 2;
    }

    /** Range `items` en grille de `cols` colonnes de même largeur. */
    static void grid(Context c, LinearLayout parent, java.util.List<View> items, int cols) {
        if (cols <= 1) {
            for (View v : items) parent.addView(v);
            return;
        }
        for (int i = 0; i < items.size(); i += cols) {
            LinearLayout row = row(c);
            row.setGravity(Gravity.TOP);
            row.setBaselineAligned(false);
            for (int j = 0; j < cols; j++) {
                boolean filler = i + j >= items.size();
                // Case vide de la dernière rangée : hauteur nulle (une View vide prendrait tout).
                View v = filler ? new View(c) : items.get(i + j);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                        filler ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                lp.bottomMargin = dp(c, 12);
                if (j > 0) lp.leftMargin = dp(c, 6);
                if (j < cols - 1) lp.rightMargin = dp(c, 6);
                row.addView(v, lp);
            }
            parent.addView(row, matchWidth());
        }
    }

    /** Élément du rail de navigation (tablette) : texte, sélection en accent. */
    static TextView railItem(Context c, CharSequence s, boolean selected) {
        TextView t = text(c, s, 15, selected ? R.color.ink : R.color.ink_muted);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        int p = dp(c, 14);
        t.setPadding(p, dp(c, 12), p, dp(c, 12));
        if (selected) {
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(dp(c, 10));
            d.setColor((color(c, R.color.accent) & 0x00FFFFFF) | 0x33000000);
            t.setBackground(d);
        } else {
            clickable(t);
        }
        LinearLayout.LayoutParams lp = matchWidth();
        lp.bottomMargin = dp(c, 4);
        t.setLayoutParams(lp);
        return t;
    }

    // --- Textes --------------------------------------------------------------

    static TextView text(Context c, CharSequence s, float sp, int colorRes) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color(c, colorRes));
        return t;
    }

    static TextView title(Context c, CharSequence s) {
        TextView t = text(c, s, 20, R.color.ink);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    static TextView heading(Context c, CharSequence s) {
        TextView t = text(c, s, 16, R.color.ink);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    static TextView body(Context c, CharSequence s) {
        TextView t = text(c, s, 14, R.color.ink_muted);
        t.setLineSpacing(0, 1.2f);
        return t;
    }

    static TextView label(Context c, CharSequence s) {
        TextView t = text(c, s, 12, R.color.ink_soft);
        t.setAllCaps(true);
        t.setLetterSpacing(0.08f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    static TextView mono(Context c, CharSequence s, float sp) {
        TextView t = text(c, s, sp, R.color.ink);
        t.setTypeface(Typeface.MONOSPACE);
        return t;
    }

    /** Titre de section, avec la marge du haut. */
    static TextView section(Context c, CharSequence s) {
        TextView t = label(c, s);
        t.setPadding(dp(c, 4), dp(c, 20), dp(c, 4), dp(c, 8));
        return t;
    }

    // --- Conteneurs ----------------------------------------------------------

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /** Carte blanche à bord fin et coins arrondis. */
    static LinearLayout card(Context c) {
        LinearLayout l = column(c);
        l.setBackgroundResource(R.drawable.card);
        int p = dp(c, 16);
        l.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 12);
        l.setLayoutParams(lp);
        return l;
    }

    static void clickable(View v) {
        TypedValue tv = new TypedValue();
        v.getContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        v.setForeground(v.getContext().getDrawable(tv.resourceId));
        v.setClickable(true);
        v.setFocusable(true);
    }

    static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
    }

    static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    static LinearLayout.LayoutParams matchWidth() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    static View gap(Context c, float h) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, h)));
        return v;
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(color(c, R.color.border));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 0.5f)));
        lp.topMargin = dp(c, 10);
        lp.bottomMargin = dp(c, 10);
        v.setLayoutParams(lp);
        return v;
    }

    // --- Pastilles et puces ----------------------------------------------------

    /** Pastille ronde colorée (note, gravité). */
    static TextView badge(Context c, CharSequence s, int color, float sizeDp, float textSp) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        t.setBackground(d);
        int size = dp(c, sizeDp);
        t.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return t;
    }

    /** Puce arrondie (compteurs, filtres). */
    static TextView chip(Context c, CharSequence s, boolean selected) {
        TextView t = text(c, s, 13, selected ? R.color.on_accent : R.color.ink);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(c, 100));
        d.setColor(color(c, selected ? R.color.accent : R.color.track));
        t.setBackground(d);
        t.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = wrap();
        lp.rightMargin = dp(c, 8);
        t.setLayoutParams(lp);
        return t;
    }

    /** Petite étiquette colorée (« +3,2 pts », « Corrigé »). */
    static TextView tag(Context c, CharSequence s, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(c, 6));
        d.setColor((color & 0x00FFFFFF) | 0x22000000);
        t.setBackground(d);
        t.setPadding(dp(c, 8), dp(c, 2), dp(c, 8), dp(c, 2));
        return t;
    }

    static ProgressBar bar(Context c, int value, int max, int color) {
        ProgressBar p = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        p.setMax(max);
        p.setProgress(value);
        p.setProgressTintList(ColorStateList.valueOf(color));
        p.setProgressBackgroundTintList(ColorStateList.valueOf(color(c, R.color.track)));
        return p;
    }

    static Button button(Context c, CharSequence s, boolean primary) {
        Button b = new Button(c, null, 0, primary ? R.style.Herald_Button : R.style.Herald_Button_Outline);
        b.setText(s);
        return b;
    }

    static Button flat(Context c, CharSequence s) {
        Button b = new Button(c, null, 0, android.R.style.Widget_Material_Button_Borderless_Colored);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(color(c, R.color.accent_text));
        return b;
    }

    /** Courbe des notes successives (de la plus ancienne à la plus récente). */
    static final class Sparkline extends View {
        private final int[] values;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);

        Sparkline(Context c, int[] values, int color) {
            super(c);
            this.values = values;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(dp(c, 2));
            line.setStrokeJoin(Paint.Join.ROUND);
            line.setColor(color);
            dot.setColor(color);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (values.length == 0) return;
            float pad = dp(getContext(), 4);
            float w = getWidth() - 2 * pad;
            float h = getHeight() - 2 * pad;
            int min = 100, max = 0;
            for (int v : values) {
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
            min = Math.max(0, min - 5);
            max = Math.min(100, max + 5);
            float range = Math.max(1, max - min);
            Path p = new Path();
            float lastX = pad, lastY = pad;
            for (int i = 0; i < values.length; i++) {
                float x = pad + (values.length == 1 ? w : w * i / (values.length - 1));
                float y = pad + h - h * (values[i] - min) / range;
                if (i == 0) p.moveTo(x, y);
                else p.lineTo(x, y);
                lastX = x;
                lastY = y;
            }
            canvas.drawPath(p, line);
            canvas.drawCircle(lastX, lastY, dp(getContext(), 3), dot);
        }
    }
}
