package ru.tuvio.tools.dlnaclient;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.core.view.OneShotPreDrawListener;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.Collections;
import java.util.List;
import java.util.function.ToLongFunction;

/** A small horizontal rail with stable item identities for remote focus. */
final class HomeRow<T> extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    interface Binder<T> {
        void bind(View card, T item, int position, boolean single);
    }

    private final ToLongFunction<T> key;
    private final Binder<T> binder;
    private final boolean expandSingle;
    private int layout;
    private List<T> items = Collections.emptyList();

    HomeRow(RecyclerView row, int layout, boolean expandSingle, ToLongFunction<T> key, Binder<T> binder) {
        this.layout = layout;
        this.expandSingle = expandSingle;
        this.key = key;
        this.binder = binder;
        setHasStableIds(true);
        row.setLayoutManager(new LinearLayoutManager(row.getContext(), RecyclerView.HORIZONTAL, false));
        row.setItemAnimator(null);
        row.setAdapter(this);
    }

    void submit(List<T> contents, int cardLayout) {
        layout = cardLayout;
        submit(contents);
    }

    void submit(List<T> contents) {
        items = contents;
        notifyDataSetChanged();
    }

    void focusItem(RecyclerView row, long id) {
        for (int i = 0; i < items.size(); i++) {
            if (getItemId(i) != id) continue;
            row.scrollToPosition(i);
            OneShotPreDrawListener.add(row, () -> {
                RecyclerView.ViewHolder holder = row.findViewHolderForItemId(id);
                if (holder != null) holder.itemView.requestFocus();
            });
            return;
        }
    }

    @Override public int getItemViewType(int position) { return layout; }
    @Override public long getItemId(int position) { return key.applyAsLong(items.get(position)); }
    @Override public int getItemCount() { return items.size(); }

    @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
        View card = LayoutInflater.from(parent.getContext()).inflate(type, parent, false);
        card.setClipToOutline(true);
        Ui.focus(card, true);
        return new RecyclerView.ViewHolder(card) {};
    }

    @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
        View card = holder.itemView;
        boolean single = items.size() == 1;
        if (expandSingle) {
            RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) card.getLayoutParams();
            params.width = single ? ViewGroup.LayoutParams.MATCH_PARENT : Ui.dp(card.getContext(), 396);
            params.setMarginEnd(single ? 0 : Ui.dp(card.getContext(), 14));
            card.setLayoutParams(params);
        }
        binder.bind(card, items.get(position), position, single);
    }
}
