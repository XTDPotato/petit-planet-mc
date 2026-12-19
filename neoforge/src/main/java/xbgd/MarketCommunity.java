package xbgd;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;

final class MarketCommunity {
    record Note(String id, UUID author, String name, long day, int family, String text, int likes, boolean liked) {}
    record Neighbor(UUID id, String name, int[] families, int[] prices, int[] previous, Integer returnBps) {}

    static List<Note> notes(MarketData stall, ServerPlayer viewer) {
        var result = new ArrayList<Note>();
        for (var entry : MarketData.totals(viewer.serverLevel()).data.getList("posts", Tag.TAG_COMPOUND)) {
            var post = (CompoundTag)entry;
            var votes = post.getCompound("likes");
            result.add(new Note(post.getString("id"), post.getUUID("author"), post.getString("name"),
                    post.getLong("day"), post.getInt("family"), post.getString("text"),
                    votes.size(), votes.contains(viewer.getStringUUID())));
        }
        // Original per-stall messages have no author UUID, date or crop.
        for (var line : stall.data.getList("notes", Tag.TAG_STRING)) {
            var parts = line.getAsString().split(" · ", 2);
            result.add(new Note("", null, parts.length == 2 ? parts[0] : "旧留言", 0, -1, parts[parts.length-1], 0, false));
        }
        return result;
    }

    static void post(ServerPlayer author, long day, int family, String text) {
        var board = MarketData.totals(author.serverLevel());
        var posts = board.data.getList("posts", Tag.TAG_COMPOUND);
        var post = new CompoundTag();
        post.putString("id", UUID.randomUUID().toString());
        post.putUUID("author", author.getUUID());
        post.putString("name", author.getGameProfile().getName());
        post.putLong("day", day);
        post.putInt("family", family);
        post.putString("text", text);
        posts.add(0, post);
        while (posts.size() > 40) posts.removeLast();
        board.data.put("posts", posts);
        board.setDirty();
    }

    static void like(ServerPlayer player, String id) {
        var board = MarketData.totals(player.serverLevel());
        for (var entry : board.data.getList("posts", Tag.TAG_COMPOUND)) {
            var post = (CompoundTag)entry;
            if (!id.equals(post.getString("id"))) continue;
            var votes = post.getCompound("likes");
            String voter = player.getStringUUID();
            if (votes.contains(voter)) votes.remove(voter);
            else votes.putBoolean(voter, true);
            post.put("likes", votes);
            board.setDirty();
            return;
        }
    }

    static void sale(MarketData seller, long day, long revenue, long baseline) {
        var data = seller.data;
        if (data.getLong("saleWeek") != MarketData.week(day)) {
            data.putLong("saleWeek", MarketData.week(day));
            data.putLong("revenue", 0);
            data.putLong("baseline", 0);
        }
        data.putLong("revenue", data.getLong("revenue") + revenue);
        data.putLong("baseline", data.getLong("baseline") + baseline);
        seller.setDirty();
    }

    static Neighbor quote(ServerPlayer player, ServerPlayer viewer, long now) {
        var market = MarketData.get(player.serverLevel(), player.getUUID());
        var data = market.data;
        long day = MarketData.day(now);
        market.refresh(now,player.serverLevel().getServer().overworld().getDayTime()/24000);
        var families = market.families(day);
        var prices = new int[families.length];
        var previous = new int[families.length];
        for (int i=0; i<families.length; i++) {
            prices[i] = market.price(families[i]);
            previous[i] = data.getInt("previous"+families[i]);
        }
        Integer result = null;
        long base = data.getLong("baseline");
        if ((player == viewer || !data.getBoolean("privateReturn")) && base > 0 && data.getLong("saleWeek") == MarketData.week(day)) {
            result = (int)Math.round((data.getLong("revenue") - base)*10000.0/base);
        }
        return new Neighbor(player.getUUID(),player.getGameProfile().getName(),families,prices,previous,result);
    }
}
