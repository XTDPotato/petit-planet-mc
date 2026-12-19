package xbgd;

import java.time.*;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.saveddata.SavedData;

final class MarketData extends SavedData {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    static final int SIZE = PlantCatalog.crops.size() / 5;
    static final String HARVEST = "xbgdHarvestDay";
    static final long MISSING = Long.MIN_VALUE;
    final CompoundTag data;
    private MarketData(CompoundTag data) { this.data = data; }
    static MarketData get(ServerLevel level,UUID owner) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(new Factory<>(
                () -> new MarketData(new CompoundTag()), (tag, registries) -> new MarketData(tag)), "xbgd_market_"+owner);
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) { return tag.merge(data); }
    static long now() { return Instant.now().getEpochSecond(); }
    static long day(long seconds) { return Instant.ofEpochSecond(seconds).atZone(ZONE).toLocalDate().toEpochDay(); }
    static long week(long day) { return Math.floorDiv(day + 3, 7); }
    long start(int f,long day) { return data.contains("start"+f) ? data.getLong("start"+f) : week(day)*7-3; }
    long end(int f,long day) { return data.contains("end"+f) ? data.getLong("end"+f) : start(f,day)+6; }
    void window(int f,long start,long end) {
        data.putLong("start"+f,start);
        data.putLong("end"+f,end);
        data.putLong("listed"+f,data.getLong("sequence")+1);
        data.putLong("sequence",data.getLong("sequence")+1);
        setDirty();
    }
    static long harvestDay(ItemStack stack) {
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        return tag.contains(HARVEST) ? tag.getLong(HARVEST) : MISSING;
    }
    static void stamp(ItemStack stack,long day) {
        CustomData.update(DataComponents.CUSTOM_DATA,stack,tag -> tag.putLong(HARVEST,day));
    }
    boolean current(int f,long harvest,long today) {
        return today >= start(f,today) && today <= end(f,today) && harvest >= start(f,today) && harvest <= end(f,today);
    }
    int[] families(long day) {
        int shift = Math.floorMod(week(day)-week(data.getLong("firstDay")),SIZE);
        var families = new LinkedHashSet<Integer>();
        java.util.stream.IntStream.range(0,SIZE).boxed().filter(f -> data.contains("start"+f)
                && day >= start(f,day) && day <= end(f,day)).sorted(Comparator.comparingLong((Integer f)->data.getLong("listed"+f)).reversed())
                .limit(3).forEach(families::add);
        int[] offsets = data.getBoolean("produceRotation") ? new int[]{0,1,12} : new int[]{0,4,8};
        for (int offset : offsets) if (families.size()<3) families.add((shift+offset)%SIZE);
        return families.stream().mapToInt(i->i).toArray();
    }
    boolean refresh(long seconds,long gameDay) {
        long realDay=day(seconds);
        boolean first=!data.contains("period");
        if (first) data.putBoolean("produceRotation",true);
        if (!first && realDay<=data.getLong("realDay") && gameDay<=data.getLong("gameDay")) return false;
        if (!data.contains("firstDay")) data.putLong("firstDay",day(seconds));
        for (int f=0; f<SIZE; f++) {
            int supply = data.getInt("sown"+f);
            int base = switch(f) {case 0 -> 12; case 1,12 -> 24; case 4 -> 13; case 8 -> 16; default -> 10+f%9;};
            int harvest=data.getInt("harvest"+f);
            int prior=first ? base : price(f);
            int units=first ? switch(f){case 0 -> 37; case 1 -> 80; case 12 -> 136; default -> base*4;} : quarters(f);
            if (supply+harvest>0) {
                units=Math.max(8,(int)Math.round(base*6.4/(1+(supply+harvest*2)/32.0)));
            }
            data.putInt("previous"+f,prior);
            data.putInt("previousUnits"+f,first?prior*4:quarters(f));
            data.putInt("units"+f,units);
            data.putInt("price"+f,variantPrice(units,1));
            data.putInt("sown"+f,0);
            data.putInt("harvest"+f,0);
        }
        data.putLong("period",data.getLong("period")+1);
        data.putLong("realDay",Math.max(realDay,data.getLong("realDay")));
        data.putLong("gameDay",Math.max(gameDay,data.getLong("gameDay")));
        setDirty();
        return true;
    }
    void record(int f,int count,boolean planting,ServerLevel level) {
        long now=now(),gameDay=level.getServer().overworld().getDayTime()/24000;
        refresh(now,gameDay);
        String field=(planting?"sown":"harvest")+f;
        data.putInt(field,Math.min(1_000_000,data.getInt(field)+count));
        if (planting) {
            var totals = totals(level);
            totals.data.putInt(field,Math.min(100_000_000,totals.data.getInt(field)+count));
            totals.setDirty();
        }
        String key="history_"+day(now)+"_"+gameDay;
        var history=data.getCompound(key);
        history.putLong(field,history.getLong(field)+count);
        data.put(key,history);
        setDirty();
    }
    static int growDays(int family){return SeasonCrop.growthDays(family);}
    int price(int f) { return data.getInt("price"+f); }
    static MarketData totals(ServerLevel level) {
        var totals=get(level,new UUID(0,2));
        totals.refresh(now(),level.getServer().overworld().getDayTime()/24000);
        return totals;
    }
    // Quote in quarter coins. A base of 9.25 yields 9, 19, 111, 167 and 200 after rounding.
    int quarters(int f) {
        if (data.contains("units"+f)) return data.getInt("units"+f);
        return f==0 && price(f)==9 ? 37 : price(f)*4;
    }
    static int variantPrice(int quarters,int variant) {
        int tenths=switch (variant) {
            case 0 -> 5; case 1 -> 10; case 2,3 -> 20; case 4 -> 120;
            case 5,6,7 -> 180; case 8 -> 216;
            default -> throw new IllegalArgumentException("Unknown crop grade");
        };
        return Math.max(1,(quarters*tenths+20)/40);
    }
    static int grade(ItemStack stack,int crop) {
        if (crop%5!=CropHarvest.CROWN) return crop%5;
        int color=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getInt("xbgdCrownColor");
        return color>=1 && color<=4 ? 4+color : 4;
    }
    int previousQuarters(int f) {
        return data.contains("previousUnits"+f)?data.getInt("previousUnits"+f):4*data.getInt("previous"+f);
    }
    int offer(int crop,int grade,long harvested,Market.Board board) {
        int family=crop/5;
        for(int f:board.families())if(f==family){
            int full=variantPrice(quarters(family),grade);
            return current(family,harvested,board.day()) ? full : Math.max(1,full/2);
        }
        return 0;
    }
}
