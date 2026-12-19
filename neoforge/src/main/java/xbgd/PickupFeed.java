package xbgd;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.ItemStack;

final class PickupFeed {
    static final long DISPLAY_MS = 3000;
    static final long SLIDE_MS = 210;
    record Row(CatchJournal.Notice notice, long start) {}
    private final List<Row> rows = new ArrayList<>();

    void add(CatchJournal.Notice notice, long now) {
        expire(now);
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            var stack = row.notice.stack();
            if (!ItemStack.isSameItemSameComponents(stack, notice.stack())) continue;
            var total = stack.copyWithCount(stack.getCount() + notice.stack().getCount());
            long start = row.start < 0 ? -1 : Math.max(row.start, now - SLIDE_MS);
            rows.set(i, new Row(new CatchJournal.Notice(total, notice.kind(), notice.stars()), start));
            return;
        }
        rows.add(new Row(notice, -1));
    }

    // Rows queued behind another pickup or a hidden HUD get their full display time.
    List<Row> visible(long now, int limit) {
        expire(now);
        int count = Math.min(limit, rows.size());
        for (int i = 0; i < count; i++) {
            var row = rows.get(i);
            if (row.start < 0) rows.set(i, new Row(row.notice, now));
        }
        return rows.subList(0, count);
    }

    void clear() { rows.clear(); }

    private void expire(long now) {
        rows.removeIf(row -> row.start >= 0 && now - row.start >= DISPLAY_MS);
    }
}
