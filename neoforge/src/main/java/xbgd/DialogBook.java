package xbgd;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.fml.loading.FMLPaths;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;

record DialogBook(int version, String note, List<Page> pages) {
    static final Gson JSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();
    static final int MAX_JSON = 30000;
    record Page(String id, String speaker, String text, String next, List<Choice> choices, String reward) {}
    record Choice(String label, String next) {}
    static DialogBook example() {
        return new DialogBook(1, "", List.of(
                new Page("start","多杰朗","我为你准备了<#4bb6bd>菌菇汤</>。","next",
                        List.of(new Choice("谢谢你！","gift"),new Choice("下次再来","end")),""),
                new Page("gift","多杰朗","趁热尝一尝吧。","end",List.of(),"xbgd:mushroom_soup")));
    }
    int target(int current, String dest) {
        if ("end".equals(dest)) return -1;
        if (dest == null || dest.isEmpty() || "next".equals(dest)) return current+1 < pages.size() ? current+1 : -1;
        for (int i=0; i<pages.size(); i++) if (pages.get(i).id.equals(dest)) return i;
        throw new IllegalArgumentException("找不到目标段落 "+dest);
    }
    static DialogBook parse(String json) {
        if (json.length()>MAX_JSON) throw new IllegalArgumentException("对话文件过大");
        var book=JSON.fromJson(json,DialogBook.class);
        if (book==null || book.version!=1 || book.pages==null || book.pages.isEmpty() || book.pages.size()>128)
            throw new IllegalArgumentException("需要 version 1 和 1 至 128 个段落");
        var ids=new HashSet<String>();
        for (var page:book.pages) {
            if (page==null || page.id==null || !page.id.matches("[\\p{L}\\d_-]{1,48}") || Set.of("next","end").contains(page.id) || !ids.add(page.id))
                throw new IllegalArgumentException("段落编号重复或无效");
            if (page.text==null || page.text.isBlank() || page.text.length()>2048)
                throw new IllegalArgumentException(page.id+" 正文须为 1 至 2048 个字符");
            if (page.choices==null || page.choices.size()>4) throw new IllegalArgumentException("每段可设 0 至 4 个选项");
            for(var choice:page.choices) if(choice==null || choice.label==null || choice.label.isBlank() || choice.label.length()>128)
                throw new IllegalArgumentException("选项需要 1 至 128 个字符");
            if(page.reward!=null && !page.reward.isBlank()) {
                var id=ResourceLocation.tryParse(page.reward);
                if(id==null || !BuiltInRegistries.ITEM.containsKey(id) || page.reward.equals("minecraft:air"))
                    throw new IllegalArgumentException("未知奖励图标 "+page.reward);
            }
        }
        for(int i=0;i<book.pages.size();i++) {
            var p=book.pages.get(i);
            book.target(i,p.next);
            for(var c:p.choices) book.target(i,c.next);
        }
        return book;
    }
    static Path file(String name) throws IOException {
        if(!name.matches("[\\p{L}\\d_-]{1,64}(\\.json)?")) throw new IllegalArgumentException("文件名只支持文字、数字、下划线和短横线");
        Path dir=FMLPaths.CONFIGDIR.get().resolve("petitplanet/dialogv1");
        Files.createDirectories(dir);
        return dir.resolve(name.endsWith(".json")?name:name+".json");
    }
    static String read(Path path) throws IOException {
        if (Files.isSymbolicLink(path) || Files.size(path)>MAX_JSON*4L) throw new IOException("无法读取该对话文件");
        return Files.readString(path);
    }
    static void save(String name,String json) throws IOException {
        parse(json);
        Path destination=file(name);
        Path temp=Files.createTempFile(destination.getParent(),".dialog-", ".tmp");
        try {
            Files.writeString(temp,json);
            Files.move(temp,destination,StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }
}
