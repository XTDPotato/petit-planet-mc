import java.awt.image.BufferedImage

return { cube, png ->
    def palette = [soil:[0x493126,0x5f3c2d,0xa67246], dry_soil:[0x855635,0xaf7b4e,0xc69660],
        stem:[0x28452a,0x476738,0x6e8c43], stake:[0x634726,0x9a783e,0xc0a05a],
        leaf:[0x244b26,0x477c31,0x73a644], sprout:[0x386529,0x71a43b,0x9bca4c], dry:[0x4d502d,0x757343,0xa09755],
        wilt_stem:[0x3e3925,0x554c30,0x6c6241], wilt_leaf:[0x4e5231,0x777952,0x929266],
        gold:[0xa47829,0xd8a839,0xf4cc62], cream:[0xa3885f,0xd1be91,0xf0dec0],
        red:[0xa82c27,0xd54632,0xfa7350], orange:[0xb85821,0xe47a26,0xffa44d],
        purple:[0x482244,0x79365c,0xaa587c], blue:[0x293861,0x455887,0x7190bc],
        lime:[0x546b28,0x849c43,0xb1bd66], pink:[0x9d2856,0xcc4379,0xf46f9d],
        tuber:[0x75482b,0xad7844,0xc79a5f], rind:[0x50672a,0x8eaa4c,0xbece77],
        maize:[0xaa7524,0xd8a63a,0xf3cb52], pineapple:[0x966019,0xc9932e,0xeeb646],
        berry:[0x9d3025,0xd84938,0xf58356],
        carrot_root:[0xb94708,0xf7800f,0xffb52b],
        carrot_stem:[0x205809,0x367d0f,0x579a16], carrot_leaf:[0x256e0c,0x4cae16,0x84cd27],
        carrot_leaf_light:[0x327d0c,0x5abb16,0x98d638],
        small_carrot_root:[0x79430e,0xa56617,0xc18a39],
        small_carrot_root_side:[0x79430e,0xa56617,0xc18a39],
        small_carrot_stem:[0x202d0a,0x343c0a,0x506e1f],
        small_carrot_leaf:[0x344d14,0x506e1f,0x638224],
        small_carrot_leaf_dark:[0x202d0a,0x344d14,0x506e1f]]
    def textures = [:]
    palette.each { name, colors ->
        def image = new BufferedImage(32,32,BufferedImage.TYPE_INT_ARGB)
        for (int y = 0; y < 32; y++) for (int x = 0; x < 24; x++) {
            int tone = 1
            if (name in ['soil','dry_soil','tuber']) tone = (x*23+y*37)%73 == 0 ? 2 : (x*13+y*9)%29 < 2 ? 0 : 1
            if (name in ['stem','stake']) tone = (y%7 == 4 && name == 'stake') ? 0 : (x%3 == 1 ? 2 : 1)
            if (name == 'gold') tone = (y+x%2)%3 == 0 ? 0 : (x%3 == 1 ? 2 : 1)
            if (name == 'lime') tone = x%4 == 1 ? 2 : 1
            if (name == 'rind') tone = (x+y.intdiv(3))%4 < 2 ? 0 : 1
            if (name == 'maize') tone = y%3 == 2 || (x+y.intdiv(3))%3 == 2 ? 0 : (y%3 == 0 ? 2 : 1)
            if (name == 'pineapple') tone = (x+y)%4 == 0 || (x-y)%4 == 0 ? 0 : ((x+y)%4 == 2 ? 2 : 1)
            if (name == 'berry') tone = (x+2*y)%7 == 2 ? 2 : 1
            if (name == 'carrot_root') tone = (y == 5 && x in [1,2]) || (y == 8 && x in [3,4,5]) ? 0 :
                    ((y == 2 && x in [1,2,3]) || (y == 3 && x == 2) ? 2 : 1)
            if (name == 'carrot_stem') tone = x % 2
            if (name in ['small_carrot_root','small_carrot_root_side']) {
                // Sampled colors on top faces; side colors compensate for Minecraft face shading.
                def stops = name == 'small_carrot_root' ?
                        [0xc18a39,0xc18a39,0xb87924,0xb87924,0xa56617,0xa56617,
                         0x915313,0x915313,0x79430e,0x66370a,0x4c2705] :
                        [0xf2b649,0xf2b649,0xeaa033,0xeaa033,0xd18322,0xd18322,
                         0x9e5c12,0x9e5c12,0x70400b,0x603207,0x4c2705]
                int row = Math.min(y,stops.size()-1)
                if (name == 'small_carrot_root_side') {
                    if (row == 4 && x % 4 in [1,2]) row = 2
                    if (row == 7 && x % 4 == 3) row = 5
                }
                int rgb = stops[row]
                image.setRGB(x,y,(0xff000000 | rgb) as int)
                continue
            }
            if (name in ['red','orange','purple','blue','pink','cream']) tone = y == 5 ? 0 : x in 1..2 && y in 1..2 ? 2 : 1
            image.setRGB(x,y,(0xff000000 | colors[tone]) as int)
        }
        png("block/crops/growth/${name}", image)
        textures[name] = "xbgd:block/crops/growth/${name}".toString()
    }
    textures.particle = textures.soil
    def box = { name, from, to, material, angle = 0, axis = 'z', pivot = null ->
        def element = cube(from,to,material,angle,axis,pivot)
        element.name = name
        assert textures[material]: "Unknown crop material ${material}"
        def (dx,dy,dz) = (0..2).collect { assert from[it]%1 == 0 && to[it]%1 == 0; (to[it]-from[it]) as int }
        element.faces.entrySet().removeIf { face ->
            int w = face.key in ['east','west'] ? dz : dx, h = face.key in ['up','down'] ? dz : dy
            if (w <= 0 || h <= 0) return true
            assert w <= 24 && h <= 32: "Crop box exceeds atlas size: ${name}"
            face.value.uv = [0,0,w/2,h/2]
            false
        }
        element
    }
    def leaf = { name,x,y,z,w,d,material,angle = 0,axis = 'z',pivot = null,turn = 0 ->
        int maxLength = material.startsWith('small_carrot_leaf') ? 10 : 8
        assert turn in [0,90,180,270] && w <= 8 && d <= maxLength
        int width = turn in [90,270] ? d : w, height = turn in [90,270] ? w : d
        def tile = "lamina_${material}_${width}_${height}".toString()
        if (!textures.containsKey(tile)) {
            def colors = palette[material]
            assert colors
            def image = new BufferedImage(32,32,BufferedImage.TYPE_INT_ARGB)
            for (int row = 0; row < height; row++) for (int col = 0; col < width; col++) {
                int mid = (width-1).intdiv(2)
                if (material.startsWith('carrot_leaf')) {
                    double across = Math.abs(col - (width-1)/2)
                    double length = row / (height-1)
                    double edge = width * (length < .15 ? .18 : length < .3 ? .32 : length < .73 ? .5 :
                            length < .88 ? .38 : .12)
                    if (across > edge || (row in [3,5] && across >= (width-1)/2 && (col+row)%3 == 0)) continue
                    int tone = col == mid || (row in [2,4] && across == 1) ? 2 :
                            (col < mid && across > 1 ? 0 : 1)
                    image.setRGB(col,row,(0xff000000 | colors[tone]) as int)
                    continue
                }
                if (material.startsWith('small_carrot_leaf')) {
                    double across = Math.abs(col - (width-1)/2)
                    double reach = (row == 0 || row >= height-2) ? 0.5 :
                            (row == 2 && col == 0 ? 1 : (width-1)/2)
                    if (across > reach) continue
                    int tone = col == mid && row < height-2 ? 2 : (col > mid && row % 3 != 0 ? 1 : 0)
                    image.setRGB(col,row,(0xff000000 | colors[tone]) as int)
                    continue
                }
                if (width > 2 && height > 2 && (row == 0 && Math.abs(col-(width-1)/2) > 0.75 ||
                        row == height-1 && (col == 0 || col == width-1) ||
                        width > 4 && height > 4 && row == 2 && (col == 0 || col == width-1))) continue
                int tone = col == mid ? 2 : col > mid ? 1 : (row % 3 == 1 ? 2 : 1)
                image.setRGB(col,row,(0xff000000 | colors[tone]) as int)
            }
            png("block/crops/growth/${tile}",image)
            textures[tile] = "xbgd:block/crops/growth/${tile}".toString()
        }
        def element = cube([x,y,z],[x+w,y,z+d],tile,angle,axis,pivot)
        element.name = name
        element.faces.keySet().retainAll(['up','down'])
        element.faces.each { face, data -> data.uv = [0,0,width/2,height/2]; data.rotation = turn }
        element
    }
    def stem = { name,x,y,z,height,material = 'stem' -> box(name,[x,y,z],[x+1,y+height,z+1],material) }
    def group = { List parts,int index -> parts.collect { it + [name:"fruit_${index}_${it.name}".toString()] } }
    [box:box,leaf:leaf,stem:stem,group:group,textures:textures]
}
