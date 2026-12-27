package id.tabdock.docklauncher;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class AppGridAdapter extends BaseAdapter {
    private final Context ctx;
    private final List<AppItem> items = new ArrayList<>();
    private final boolean compact;

    public AppGridAdapter(Context ctx, boolean compact) {
        this.ctx = ctx;
        this.compact = compact;
    }

    public void setItems(List<AppItem> list) {
        items.clear();
        items.addAll(list);
        notifyDataSetChanged();
    }

    @Override public int getCount() { return items.size(); }
    @Override public AppItem getItem(int position) { return items.get(position); }
    @Override public long getItemId(int position) { return position; }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics());
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        LinearLayout cell;
        ImageView iconView;
        TextView labelView;

        if (convertView == null) {
            cell = new LinearLayout(ctx);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            int pad = dp(compact ? 10 : 12);
            cell.setPadding(pad, pad, pad, pad);

            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#111B2E"));
            bg.setCornerRadius(dp(14));
            bg.setStroke(dp(1), Color.parseColor("#1E293B"));
            cell.setBackground(bg);

            iconView = new ImageView(ctx);
            int iconSize = dp(compact ? 42 : 52);
            cell.addView(iconView, new LinearLayout.LayoutParams(iconSize, iconSize));

            labelView = new TextView(ctx);
            labelView.setTextColor(Color.parseColor("#E2E8F0"));
            labelView.setTextSize(compact ? 12 : 13);
            labelView.setGravity(Gravity.CENTER);
            labelView.setMaxLines(1);
            labelView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(8);
            cell.addView(labelView, lp);

            cell.setTag(new View[]{iconView, labelView});
        } else {
            cell = (LinearLayout) convertView;
            View[] holder = (View[]) cell.getTag();
            iconView = (ImageView) holder[0];
            labelView = (TextView) holder[1];
        }

        AppItem item = items.get(position);
        iconView.setImageDrawable(item.icon);
        labelView.setText(item.label);
        return cell;
    }
}
