package com.samsung.android.watch.weather.mod.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.recyclerview.widget.Y0;
import androidx.recyclerview.widget.h0;
import androidx.wear.widget.SeslwWearableRecyclerViewItemInterface;

import com.samsung.android.watch.weather.mod.CityData;

import java.util.ArrayList;
import java.util.List;

/**
 * 城市页列表。行布局复用官方 locations_item_view_holder 的
 * SizeLimitedTextView / 颜色 / 16sp+12sp / 57dp 行高，并加官方的
 * LocationsRoundedItemDecoration 圆角（由 Activity 反射添加）。
 */
public final class CityAdapter extends h0<CityAdapter.VH>
        implements SeslwWearableRecyclerViewItemInterface {

    public interface Listener {
        void onRow(CityRow row);

        void onDelete(CityData city);
    }

    private final Context context;
    private final LayoutInflater inflater;
    private final Listener listener;
    private final List<CityRow> rows = new ArrayList<>();
    private final int itemLayout;
    private final int sectionLayout;

    public CityAdapter(Context context, Listener listener) {
        this.context = context;
        this.inflater = LayoutInflater.from(context);
        this.listener = listener;
        this.itemLayout = Ui.layout(context, "mod_city_item");
        this.sectionLayout = Ui.layout(context, "mod_section_header");
    }

    public void setRows(List<CityRow> newRows) {
        rows.clear();
        if (newRows != null) {
            rows.addAll(newRows);
        }
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position).type;
    }

    @Override
    public VH onCreateViewHolder(ViewGroup parent, int viewType) {
        int layout = viewType == CityRow.TYPE_SECTION ? sectionLayout : itemLayout;
        View view = inflater.inflate(layout, parent, false);
        return new VH(view, viewType == CityRow.TYPE_SECTION);
    }

    @Override
    public void onBindViewHolder(VH holder, int position) {
        CityRow row = rows.get(position);
        if (row.type == CityRow.TYPE_SECTION) {
            holder.title.setText(row.title);
            return;
        }

        holder.title.setText(row.title);
        holder.subtitle.setText(row.subtitle);
        Ui.visible(holder.subtitle, row.subtitle != null && row.subtitle.length() > 0);
        Ui.visible(holder.icon, row.type != CityRow.TYPE_MESSAGE
                && row.type != CityRow.TYPE_LOADING);

        if (row.deletable && row.city != null) {
            Ui.visible(holder.delete, true);
            holder.delete.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onDelete(row.city);
                }
            });
        } else {
            Ui.visible(holder.delete, false);
            holder.delete.setOnClickListener(null);
        }

        if (row.action != CityRow.ACTION_NONE) {
            holder.itemView.setClickable(true);
            holder.itemView.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onRow(row);
                }
            });
        } else {
            holder.itemView.setOnClickListener(null);
            holder.itemView.setClickable(false);
        }
        holder.itemView.setContentDescription(row.title
                + (row.subtitle == null || row.subtitle.isEmpty() ? "" : " " + row.subtitle));
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    @Override
    public int seslwGetStickyType(int position) {
        return 0;
    }

    @Override
    public boolean seslwIsResizeEnabled(int position) {
        return position > 0 && position < rows.size();
    }

    public static final class VH extends Y0 {
        final ImageView icon;
        final TextView title;
        final TextView subtitle;
        final TextView delete;

        VH(View view, boolean section) {
            super(view);
            icon = section ? null : view.findViewById(Ui.id(view.getContext(), "mod_item_icon"));
            title = view.findViewById(section
                    ? Ui.id(view.getContext(), "mod_section_title")
                    : Ui.id(view.getContext(), "mod_item_title"));
            subtitle = section ? null
                    : view.findViewById(Ui.id(view.getContext(), "mod_item_sub"));
            delete = section ? null
                    : view.findViewById(Ui.id(view.getContext(), "mod_item_delete"));
        }
    }
}
