package xbgd;

import com.google.gson.JsonParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;

record DecorationSize(double scale, double bottom, double height, double width, double depth) {
    static final double CELL = 1d / 3;
    private static final DecorationSize REEF = new DecorationSize(1, 0, 23d / 16, 2, 2);
    private static final DecorationSize SINGLE_REEF = new DecorationSize(1, 0, 23d / 16, 2, 1);
    private static final DecorationSize TRIPLE_REEF = new DecorationSize(1, 0, 2, 2, 2);
    private static final DecorationSize LOW_REEF = new DecorationSize(1, 0, 24d / 16, 2, 2);
    private static final DecorationSize CAP_REEF = new DecorationSize(1, 0, 28d / 16, 2, 2);
    private static final ConcurrentHashMap<String,DecorationSize> cache = new ConcurrentHashMap<>();

    static DecorationSize of(ItemStack stack) {
        var d = Furniture.get(stack);
        if (d!=null) return new DecorationSize(1,.5,d.cells().stream().mapToInt(c->c.y()+1).max().orElse(1),
                d.width(),d.depth());
        if (stack.is(Xbgd.SHORE_REEF_SINGLE.get())) return SINGLE_REEF;
        if (stack.is(Xbgd.SHORE_REEF_TRIPLE.get())) return TRIPLE_REEF;
        if (stack.is(Xbgd.SHORE_REEF_LOW.get())) return LOW_REEF;
        if (stack.is(Xbgd.SHORE_REEF_CAP.get())) return CAP_REEF;
        if (stack.is(Xbgd.SHORE_REEF.get())) return REEF;
        return cache.computeIfAbsent(BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath(), DecorationSize::load);
    }

    double width(int quarterTurns) { return (quarterTurns & 1) == 0 ? width : depth; }
    double depth(int quarterTurns) { return (quarterTurns & 1) == 0 ? depth : width; }

    private static DecorationSize load(String id) {
        for (int depth=0; depth<4; depth++) {
            var input = DecorationSize.class.getResourceAsStream("/assets/xbgd/models/item/"+id+".json");
            if (input==null) break;
            try (var reader=new InputStreamReader(input,StandardCharsets.UTF_8)) {
                var model=JsonParser.parseReader(reader).getAsJsonObject();
                if (model.has("base")) model=model.getAsJsonObject("base");
                if (model.has("classic")) model=model.getAsJsonObject("classic");
                if (!model.has("elements")) {
                    if (!model.has("parent") || !model.get("parent").getAsString().startsWith("xbgd:item/")) break;
                    id=model.get("parent").getAsString().substring("xbgd:item/".length());
                    continue;
                }
                double low=16, high=0, radius=0, radiusX=0, radiusZ=0;
                for (var part:model.getAsJsonArray("elements")) {
                    var from=part.getAsJsonObject().getAsJsonArray("from");
                    var to=part.getAsJsonObject().getAsJsonArray("to");
                    low=Math.min(low,from.get(1).getAsDouble());
                    high=Math.max(high,to.get(1).getAsDouble());
                    radiusX=Math.max(radiusX,Math.max(8-from.get(0).getAsDouble(),to.get(0).getAsDouble()-8));
                    radiusZ=Math.max(radiusZ,Math.max(8-from.get(2).getAsDouble(),to.get(2).getAsDouble()-8));
                }
                radius = Math.max(radiusX,radiusZ);
                double scale=Math.min(.74, (CELL-.012)*8/Math.max(.01,radius));
                return new DecorationSize(scale,scale*(8-low)/16, scale*(high-low)/16,CELL,CELL);
            } catch (java.io.IOException e) { break; }
        }
        return new DecorationSize(.32,.16,.32,CELL,CELL);
    }
}
