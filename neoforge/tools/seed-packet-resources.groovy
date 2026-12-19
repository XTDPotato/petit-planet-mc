import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

return { File output, File geometry, File roundGeometry ->
    def parser = new JsonSlurper()
    int width = 32, height = 32
    def readGeometry = { File file ->
        def source = parser.parse(file)['minecraft:geometry'].first()
        assert source.description.texture_width == width && source.description.texture_height == height
        def cubes = source.bones.collectMany { it.cubes }
        def elements = cubes.collect { cube ->
            def origin = cube.origin
            def size = cube.size
            def faces = cube.uv.collectEntries { side, face ->
                def (u,v) = face.uv
                def (w,h) = face.uv_size
                def expected = side in ['east','west'] ? [size[2],size[1]] :
                               side in ['up','down'] ? [size[0],size[2]] : [size[0],size[1]]
                assert [w,h] == expected && u >= 0 && v >= 0 && u + w <= width && v + h <= height
                def flip = side in ['east','west','up','down']
                def javaFace = side == 'east' ? 'west' : side == 'west' ? 'east' : side
                [(javaFace): [texture:'#packet', uv: [(flip ? u+w : u) / 2, v / 2,
                                                       (flip ? u : u+w) / 2, (v+h) / 2]]]
            }
            def from = [8 - origin[0] - size[0],origin[1],origin[2] + 8]
            [from:from, to:(0..2).collect { from[it] + size[it] }, faces:faces]
        }
        [cubes, elements]
    }
    def (cubes, elements) = readGeometry(geometry)
    def (roundCubes, roundElements) = readGeometry(roundGeometry)
    def crops = parser.parse(new File(output, 'xbgd-crop-growth.json'))
    def assets = new File(output, 'assets/xbgd')
    def write = { String path, model ->
        def file = new File(assets, path)
        file.parentFile.mkdirs()
        file.setText(JsonOutput.toJson(model), 'UTF-8')
    }
    def glyphs = [
        wheat:         [0xa86725,0xe6ad36,0xffd866, ['..+@+..','.+@+@..','..+@++.','.+@+@..','...|...']],
        tomato:        [0xa62d2a,0xe95235,0xff8750, ['...@...','..|||..','.+***+.','+*****+','.+++++.']],
        passion_fruit: [0x663960,0x985675,0xffbd46, ['.+***+.','+**@**+','+*@@@*+','+**@**+','.+***+.']],
        melon:         [0x538334,0x86ac39,0xd1d463, ['...|...','.+***+.','+*@*@*+','+*@*@*+','.+***+.']],
        rice:          [0xae7a38,0xe7bd67,0xffdea4, ['..@.@..','..*@*..','.*+|*@.','.@@|*..','...|...']],
        potato:        [0x956034,0xc68a4c,0xf6ba67, ['..+**+.','.+****+','+*@***+','+***+*.','.+**+..']],
        pineapple:     [0xb28028,0xe5ad3c,0xfed45e, ['..|||..','...|...','.+*@*+.','.+@*@+.','..+++..']],
        cabbage:       [0x49702f,0x77a852,0xaccc78, ['..***..','.+@@@+.','+*@*@*+','+**@**+','.+++++.']],
        pepper:        [0x9c312d,0xdf4e38,0xff8a54, ['....||.','...+**+','...**@+','..*@@+.','+++*+..']],
        corn:          [0xb9852b,0xe9b648,0xffda66, ['....@..','...@@+.','..+@*|.','.|*||..','..||...']],
        strawberry:    [0x9d3030,0xe05142,0xffb079, ['..|||..','.+***+.','.+@*@+.','..*@*..','...+...']],
        cucumber:      [0x326135,0x5f9d49,0x99be63, ['.....|.','...+**+','..**@+.','.+*@+..','.+*+...']],
        carrot:        [0xb6572c,0xef8b43,0xffb557, ['....||.','...**|.','..+@*..','..**...','.+.....']],
        eggplant:      [0x553455,0x855581,0xbc80ad, ['.....|.','....||.','..***+.','.+*@@+.','..+++..']],
        garlic:        [0xa98978,0xe3cbb1,0xffedd4, ['...|...','..*|*..','.+@*@+.','+*@*@*+','.+++++.']],
        dragon_fruit:  [0x9a3268,0xe8558a,0xff8aad, ['...|...','.+***+.','|**@**|','.+***+.','..|+|..']],
        blueberry:     [0x3e4c80,0x607cb0,0xa3a6dc, ['..|+*+.','.+*@@+.','.+@+++.','..++**.','...++..']]
    ]
    assert glyphs.keySet() == crops*.id.toSet(): 'Seed designs must match the crop catalog'
    crops.each { crop ->
        String id = crop.id
        def (dark,ink,highlight,rows) = glyphs[id]
        assert rows.size() == 5 && rows.every { it.size() == 7 }
        def image = new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB)
        def fill = { int x, int y, int w, int h, int color ->
            for (int row = y; row < y+h; row++) {
                for (int col = x; col < x+w; col++) image.setRGB(col,row,-16777216 | color)
            }
        }
        fill(0,0,10,14,0xb18551)
        fill(12,0,10,14,0xa77549)
        fill(24,0,8,14,0xc2965c)
        fill(25,4,2,9,0xd2a86d)
        fill(29,4,2,9,0xa6794c)
        fill(0,18,10,4,0xd1ab73)
        fill(12,18,10,6,0x956b47)
        fill(1,24,8,4,0xeac48b)
        fill(13,24,8,4,0xa87849)
        fill(1,5,8,7,0xebcf9e)
        fill(1,5,8,1,0xf9dfae)
        fill(1,11,8,1,0xdabc89)
        fill(0,4,10,1,dark)
        fill(1,4,8,1,ink)
        fill(0,12,10,1,dark)
        fill(2,12,6,1,ink)
        fill(1,1,8,1,0xeac58e)
        fill(13,1,8,1,0xd9b272)
        fill(1,2,8,1,0x936849)
        fill(13,2,8,1,0x936849)
        fill(4,3,2,1,ink)
        fill(13,5,8,6,0xcdab76)
        fill(16,5,2,7,0xb58657)
        fill(14,7,6,3,dark)
        fill(15,8,4,1,ink)
        fill(16,8,2,1,highlight)
        fill(3,25,4,1,ink)
        def pixels = ['+':dark, '*':ink, '@':highlight, '|':0x578047]
        rows.eachWithIndex { row, y ->
            (0..<row.length()).each { x ->
                String symbol = row[x]
                if (symbol != '.') fill(x+2,y+6,1,1,pixels[symbol])
            }
        }
        def writeSkin = { String skin, BufferedImage bitmap, modelCubes ->
            assert modelCubes.every { cube -> cube.uv.values().every { face ->
                def (u,v) = face.uv
                def (w,h) = face.uv_size
                (u..<(u+w)).every { x -> (v..<(v+h)).every { y -> (bitmap.getRGB(x,y) >>> 24) == 255 } }
            }}
            def png = new File(assets, "textures/${skin}.png")
            png.parentFile.mkdirs()
            ImageIO.write(bitmap, 'png', png)
        }
        String skin = "item/crops/${id}_packet"
        writeSkin(skin, image, cubes)
        def held = [
            textures: [packet:"xbgd:${skin}", particle:'#packet'], elements:elements,
            display: [
                thirdperson_righthand:[rotation:[0,0,12], translation:[0,3,1], scale:[0.72,0.72,0.72]],
                thirdperson_lefthand:[rotation:[0,0,12], translation:[0,3,1], scale:[0.72,0.72,0.72]],
                firstperson_righthand:[rotation:[0,-26,22], translation:[1,2,0], scale:[1,1,1]],
                firstperson_lefthand:[rotation:[0,-26,22], translation:[1,2,0], scale:[1,1,1]],
                ground:[rotation:[0,0,0], translation:[0,2,0], scale:[0.5,0.5,0.5]],
                fixed:[rotation:[0,180,0], translation:[0,0,0], scale:[1,1,1]]
            ]
        ]
        write("models/item/crops/${id}_packet.json", held)

        // The front and side strips continue across the stepped silhouette.
        image = new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB)
        fill(0,0,12,14,0xe49b42)
        fill(0,0,12,1,0xf8bf65)
        fill(0,1,12,1,0xcd7d31)
        fill(0,3,12,2,0xf4ad50)
        fill(0,5,12,1,0xefaa49)
        fill(0,11,12,2,0xd08536)
        fill(0,13,12,1,0xae6129)
        fill(0,6,1,5,0xcf7a2f)
        fill(11,6,1,5,0xbb6b2e)
        fill(10,5,1,7,0xd68a35)
        fill(1,6,1,2,0xf6af52)
        fill(13,0,10,14,0xcc7d32)
        fill(13,0,10,1,0xf4ae54)
        fill(13,3,10,2,0xe39a44)
        fill(13,5,10,2,0xd88a36)
        fill(13,11,10,3,0xb76a2f)
        fill(14,7,1,4,0xb96a2c)
        fill(16,6,2,4,0xe2963c)
        fill(0,16,12,10,0xe39a44)
        fill(1,17,10,8,0xf0a94d)
        fill(3,19,6,4,0xeaa047)
        fill(14,18,8,6,0xf3a949)
        fill(15,19,6,4,0xffbd63)
        fill(16,20,4,2,0xb86d2d)
        fill(17,20,2,1,0xd38b3c)
        fill(24,1,7,1,0x467737)
        fill(25,1,2,1,0x639342)
        fill(29,1,1,1,0x315c30)
        fill(24,4,2,2,0x568538)
        fill(24,4,1,1,0x80a94d)
        fill(25,5,1,1,0x345e2b)

        for (int y = 4; y <= 12; y++) {
            for (int x = 1; x <= 10; x++) {
                double distance = (x - 5.5) ** 2 + (y - 8) ** 2
                if (distance <= 21) fill(x,y,1,1,distance <= 14 ? 0xffe9b9 : y <= 7 ? 0x75a240 : 0x4d8138)
            }
        }
        rows.eachWithIndex { row, y ->
            (0..<row.length()).each { x ->
                String symbol = row[x]
                if (symbol != '.') fill(x+2,y+6,1,1,pixels[symbol])
            }
        }
        String roundSkin = "item/crops/${id}_round_packet"
        writeSkin(roundSkin, image, roundCubes)
        write("models/item/crops/${id}_round_packet.json", held + [
            textures: [packet:"xbgd:${roundSkin}", particle:'#packet'],
            elements: roundElements
        ])
        def modelPath = "models/item/${id}_seeds.json".toString()
        def icon = parser.parse(new File(assets, modelPath))
        write(modelPath, [
            loader:'neoforge:separate_transforms', gui_light:'front',
            textures:[particle:"xbgd:${roundSkin}"], base:[parent:"xbgd:item/crops/${id}_round_packet"],
            perspectives:[gui:icon]
        ])
    }
}
