package xbgd;

import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class MarketGameTests {
    @GameTest(templateNamespace="minecraft",template="bastion/mobs/empty")
    public static void pricesRoundOnceAndMatchSale(GameTestHelper helper) {
        var data=MarketData.get(helper.getLevel(),UUID.randomUUID());
        var board=Market.board(data,MarketData.now(),helper.getLevel());
        int[][] examples={{5,9,19,19,111,167,167,167,200},{10,20,40,40,240,360,360,360,432}};
        for (int f=0;f<examples.length;f++) {
            for(int grade=0;grade<examples[f].length;grade++) {
                int expected=examples[f][grade];
                int crop=f*5+Math.min(4,grade);
                helper.assertTrue(MarketData.variantPrice(data.quarters(f),grade)==expected,"Unexpected grade price");
                var stack=PlantCatalog.variant(f,crop%5);
                int color=grade-4;
                if(color>0)net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                        stack,tag->tag.putInt("xbgdCrownColor",color));
                helper.assertTrue(MarketData.grade(stack,crop)==grade,"Wrong grade");
                helper.assertTrue(data.offer(crop,grade,board.day(),board)==expected,"Wrong sale price");
                helper.assertTrue(data.offer(crop,grade,board.day()-8,board)==expected/2,"Wrong old harvest price");
            }
        }
        helper.assertTrue(board.prices()[12]==34 && board.previous()[12]==24,"Unexpected carrot price");
        helper.succeed();
    }

    @GameTest(templateNamespace="minecraft",template="bastion/mobs/empty")
    public static void returnPrivacyAndVotes(GameTestHelper helper) {
        var author=CreatureGameTests.mockPlayer(helper);
        var viewer=CreatureGameTests.mockPlayer(helper);
        var level=helper.getLevel();
        var profile=MarketData.get(level,author.getUUID());
        long now=MarketData.now(),day=MarketData.day(now);
        try {
            MarketCommunity.sale(profile,day,9,12);
            MarketCommunity.sale(profile,day,34,24);
            helper.assertTrue(MarketCommunity.quote(author,viewer,now).returnBps()==1944,"Return must be weighted by value");
            profile.data.putBoolean("privateReturn",true);
            helper.assertTrue(MarketCommunity.quote(author,viewer,now).returnBps()==null,"Private return exposed");
            helper.assertTrue(MarketCommunity.quote(author,author,now).returnBps()==1944,"Own return hidden");
            MarketCommunity.post(author,day,1,"今天有番茄");
            var post=MarketCommunity.notes(profile,viewer).getFirst();
            helper.assertTrue(post.author().equals(author.getUUID()) && post.day()==day && post.family()==1,"Post metadata lost");
            MarketCommunity.like(viewer,post.id());
            helper.assertTrue(MarketCommunity.notes(profile,viewer).getFirst().liked()
                    && MarketCommunity.notes(profile,author).getFirst().likes()==1,"Vote missing");
            MarketCommunity.like(viewer,post.id());
            helper.assertTrue(MarketCommunity.notes(profile,author).getFirst().likes()==0,"Vote duplicated");
        } finally {
            level.getServer().getPlayerList().remove(author);
            level.getServer().getPlayerList().remove(viewer);
        }
        helper.succeed();
    }
}
