package xbgd;

import java.util.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

record MarketRequest(String token,String action,String text,Map<Integer,Integer> amounts) implements CustomPacketPayload {
    static final Type<MarketRequest> TYPE=new Type<>(Xbgd.id("market_action"));
    static final StreamCodec<RegistryFriendlyByteBuf,MarketRequest> CODEC=StreamCodec.of((b,r)->{
        b.writeUtf(r.token,36); b.writeUtf(r.action,8); b.writeUtf(r.text,80);
        b.writeMap(r.amounts,(buf,i)->buf.writeInt(i),(buf,i)->buf.writeVarInt(i));
    },b->new MarketRequest(b.readUtf(36),b.readUtf(8),b.readUtf(80),
            b.readMap(net.minecraft.network.FriendlyByteBuf.limitValue(HashMap::new,150),
                    buf->buf.readInt(),buf->buf.readVarInt())));
    public Type<MarketRequest> type(){return TYPE;}
}
