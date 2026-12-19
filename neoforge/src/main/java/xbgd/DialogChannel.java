package xbgd;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import java.nio.file.Files;

final class DialogChannel {
    record View(String mode,String key,String data) implements CustomPacketPayload {
        static final Type<View> TYPE=new Type<>(Xbgd.id("story_view"));
        static final StreamCodec<RegistryFriendlyByteBuf,View> CODEC=StreamCodec.of(
                (b,v)->{b.writeUtf(v.mode,16);b.writeUtf(v.key,128);b.writeUtf(v.data,limit(v.mode));},
                b->{String mode=b.readUtf(16);return new View(mode,b.readUtf(128),b.readUtf(limit(mode)));});
        private static int limit(String mode){return mode.equals("market") || mode.equals("farm") ? 250_000 : DialogBook.MAX_JSON;}
        public Type<View> type(){return TYPE;}
    }
    record Save(String name,String json) implements CustomPacketPayload {
        static final Type<Save> TYPE=new Type<>(Xbgd.id("story_save"));
        static final StreamCodec<RegistryFriendlyByteBuf,Save> CODEC=StreamCodec.of(
                (b,v)->{b.writeUtf(v.name,80);b.writeUtf(v.json,DialogBook.MAX_JSON);},
                b->new Save(b.readUtf(80),b.readUtf(DialogBook.MAX_JSON)));
        public Type<Save> type(){return TYPE;}
    }
    static void register(PayloadRegistrar r){
        r.playToClient(View.TYPE,View.CODEC,(v,c)->StoryClient.receive(v));
        r.playToServer(Save.TYPE,Save.CODEC,(v,c)->{
            if (!(c.player() instanceof ServerPlayer p) || !p.hasPermissions(2)) return;
            String result;
            try { DialogBook.save(v.name,v.json); result="已保存 "+DialogBook.file(v.name).getFileName(); }
            catch(Exception e){result="保存失败 "+e.getMessage();}
            send(p,"status","",result);
        });
    }
    static void send(ServerPlayer p,String mode,String key,String data){
        PacketDistributor.sendToPlayer(p,new View(mode,key,data));
    }
    static void commands(RegisterCommandsEvent event){
        var recipients = Commands.argument("players",EntityArgument.players());
        for (String vertical : java.util.List.of("top","center","bottom")) {
            for (String horizontal : java.util.List.of("left","center","right")) {
                String anchor = vertical + "|" + horizontal;
                recipients.then(Commands.literal(anchor).then(Commands.argument("x",IntegerArgumentType.integer(-8192,8192))
                        .then(Commands.argument("y",IntegerArgumentType.integer(-8192,8192))
                                .then(Commands.argument("text",StringArgumentType.greedyString()).executes(c -> {
                                    String key = anchor+" "+IntegerArgumentType.getInteger(c,"x")+" "+IntegerArgumentType.getInteger(c,"y");
                                    var players = EntityArgument.getPlayers(c,"players");
                                    for (var p : players) send(p,"toast",key,StringArgumentType.getString(c,"text"));
                                    return players.size();
                                })))));
            }
        }
        event.getDispatcher().register(Commands.literal("petitplanet_toast").requires(s -> s.hasPermission(2)).then(recipients));
        var editor=Commands.literal("editor").executes(c->editor(c.getSource().getPlayerOrException(),"story"));
        editor.then(Commands.argument("file",StringArgumentType.string()).executes(c->
                editor(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"file"))));
        event.getDispatcher().register(Commands.literal("petitplanet_dialogv1").requires(s->s.hasPermission(2)).then(editor));
        var entities=Commands.argument("entities",EntityArgument.entities());
        entities.then(Commands.literal("hide").executes(c->affinity(EntityArgument.getEntities(c,"entities"),-1)));
        entities.then(Commands.literal("show").then(Commands.argument("percent",IntegerArgumentType.integer(0,100))
                .executes(c->affinity(EntityArgument.getEntities(c,"entities"),IntegerArgumentType.getInteger(c,"percent")))));
        event.getDispatcher().register(Commands.literal("petitplanet_affinity").requires(s->s.hasPermission(2)).then(entities));
        event.getDispatcher().register(Commands.literal("petitplanet_reward").requires(s->s.hasPermission(2))
                .then(Commands.argument("players",EntityArgument.players()).then(Commands.argument("item",net.minecraft.commands.arguments.ResourceLocationArgument.id())
                        .executes(c->{
                            var id=net.minecraft.commands.arguments.ResourceLocationArgument.getId(c,"item");
                            if(!net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(id)) return 0;
                            var players=EntityArgument.getPlayers(c,"players");
                            for(var p:players) send(p,"reward","",id.toString());
                            return players.size();
                        }))));
    }
    private static int editor(ServerPlayer player,String name){
        try {
            var path=DialogBook.file(name);
            String json=Files.exists(path)?DialogBook.read(path):DialogBook.JSON.toJson(DialogBook.example());
            DialogBook.parse(json);
            send(player,"editor",name,json);return 1;
        }catch(Exception e){player.sendSystemMessage(Component.literal("打开失败 "+e.getMessage()));return 0;}
    }
    private static int affinity(java.util.Collection<? extends net.minecraft.world.entity.Entity> entities,int percent){
        for(var e:entities) PacketDistributor.sendToPlayersTrackingEntityAndSelf(e,
                new View("affinity",e.getUUID().toString(),Integer.toString(percent)));
        return entities.size();
    }
}
