package xbgd;

import net.minecraft.client.gui.GuiGraphics;

final class BackpackIcons {
    private BackpackIcons() {}

    static void draw(GuiGraphics gui, String id, int size, int color) {
        String[] mask = switch (id) {
            case "food" -> new String[] {
                    ".###.....", "#####.#.#", "##.##..#.", "#...#####", "##.######",
                    "#########", "####.####", ".##..###.", "......#.."
            };
            case "materials" -> new String[] {
                    ".........", "###...###", ".###.###.", "..#####..", "....#....",
                    "...###...", "..#####..", ".#######.", "..#####.."
            };
            case "beasts" -> new String[] {
                    "..###....", "......#..", "..####.##", ".#######.", "##.#####.",
                    "#.######.", "##.####..", ".######..", "..###...."
            };
            case "clothing" -> new String[] {
                    "..##.##..", ".#######.", "#########", "###...###", ".##...##.",
                    "..##.##..", "..#####..", "..#####..", "...###..."
            };
            case "furniture" -> new String[] {
                    ".###.###.", ".###.###.", ".#.#.#.#.", ".###.###.", ".###.###.",
                    ".........", ".#######.", "..#####..", "..#...#.."
            };
            case "hanger" -> new String[] {
                    "...###...", "...#..#..", ".....##..", "....##...", "...###...",
                    "..#...#..", ".#.....#.", "#########", "........."
            };
            default -> new String[] {
                    "..#...#..", "..##.##..", ".#######.", ".#######.", ".#######.",
                    ".###.#.#.", ".#######.", "..#####..", "........."
            };
        };
        gui.pose().pushPose();
        gui.pose().translate(-size / 2f, -size / 2f, 0);
        gui.pose().scale(size / 9f, size / 9f, 1);
        for (int y = 0; y < mask.length; y++) {
            for (int x = 0; x < mask[y].length(); x++) {
                if (mask[y].charAt(x) == '#') gui.fill(x, y, x + 1, y + 1, color);
            }
        }
        gui.pose().popPose();
    }
}
