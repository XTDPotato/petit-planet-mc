import java.awt.image.BufferedImage

return { cube, png ->
    def atlas = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
    def texels = [
        wood    : [[16,0],  [0x61451f,0x92713a,0xb5914c,0xc8a967], [
            '201','201','201','101','201','201','201','301']],
        stem    : [[20,0],  [0x274428,0x385b31,0x53743a,0x779445], [
            '22222111','22222211','12222211','11222211','22222211','22222211','22222211','32222111']],
        red     : [[0,8],   [0xb33226,0xce412d,0xe25237,0xf7774d], [
            '223322','233222','222222','222221','122211','011110']],
        crown   : [[8,8],   [0xcb3c2c,0xe15133,0xf5673d,0xff8054], [
            '122221','223222','233222','222221','222211','121111']],
        leaf    : [[16,8],  [0x2a4e28,0x3b692d,0x508237,0x78a348], [
            '..22..','.1222.','112221','133321','.1210.']],
        leaflet : [[24,8],  [0x294e29,0x3c6c30,0x588c3a,0x7ca648], [
            '.22.','1321','1231','.10.']],
        dryLeaf : [[0,16],  [0x4e5231,0x69683c,0x858048,0xa19657], [
            '..21..','.1221.','122211','133210','.111..']],
        calyx   : [[8,16],  [0x264627,0x365d2c,0x548334,0x779748], [
            '..2.','2331','.21.','.1..']]
    ]
    texels.each { name, tile ->
        def (xy, colors, rows) = tile
        rows.eachWithIndex { row, y ->
            row.eachWithIndex { charAt, x ->
                if (charAt != '.') atlas.setRGB(xy[0]+x, xy[1]+y, (0xff000000 | colors[charAt.toInteger()]) as int)
            }
        }
    }
    png('block/crops/tomato_plant', atlas)

    def uv = { String tile, int w, int h, int x = 0, int y = 0 ->
        def (xy, colors, rows) = texels[tile]
        assert w > 0 && h > 0 && x+w <= rows[0].size() && y+h <= rows.size() : "Invalid ${tile} UV ${w}x${h} at ${x},${y}"
        [(xy[0]+x)/2, (xy[1]+y)/2, (xy[0]+x+w)/2, (xy[1]+y+h)/2]
    }
    def part = { name, from, to, material, angle = 0, axis = 'z', pivot = null ->
        def el = cube(from,to,'skin',angle,axis,pivot)
        el.name = name
        def (dx,dy,dz) = (0..2).collect { to[it]-from[it] }
        el.faces.each { face, data ->
            boolean side = face in ['east','west']
            data.uv = uv(material, side ? dz : dx, face in ['up','down'] ? dz : dy)
        }
        el
    }
    def blade = { name, x,y,z,material,angle,axis,turn,pivot ->
        def rows = texels[material][2]
        int w = rows[0].size(), h = rows.size()
        def top = [texture:'#skin', uv:uv(material,w,h), rotation:turn]
        def el = [name:name, from:[x,y,z], to:[x+(turn%180 ? h : w),y,z+(turn%180 ? w : h)],
                  faces:[up:top,down:top + [rotation:(360-turn)%360]]]
        if (angle) el.rotation = [origin:pivot,axis:axis,angle:angle]
        el
    }
    def rod = { name,x,y,z,h,material -> part(name,[x,y,z],[x+1,y+h,z+1],material) }

    def fruit = { int x,int y,int z,int w,int h ->
        def pieces = []
        def add = { name, a,b,c,d,e,f ->
            def el = cube([x+a,y+b,z+c],[x+d,y+e,z+f],'skin')
            el.name = name
            el.faces.each { face, faceData ->
                // Project fruit texels across the whole silhouette rather than repeating each tier.
                def box = [north:[d-a,e-b,w-d,h-e], south:[d-a,e-b,a,h-e],
                           west:[f-c,e-b,c,h-e], east:[f-c,e-b,w-f,h-e]][face] ?: [d-a,f-c,a,c]
                faceData.uv = uv(face == 'up' ? 'crown' : 'red', *box)
            }
            pieces << el
        }
        add('base',1,0,1,w-1,1,w-1)
        add('waist',0,1,1,w,h-1,w-1)
        add('front',1,1,0,w-1,h-1,1)
        add('back',1,1,w-1,w-1,h-1,w)
        add('shoulder',1,h-1,1,w-1,h,w-1)
        pieces << blade('calyx',x+1,y+h,z+1,'calyx',0,'z',0,null)
        pieces << rod('fruit_stem',x+2,y+h,z+2,1,'stem')
        pieces
    }
    def foliage = { name,x,y,z,angle,axis,turn,pivot,material = 'leaf' ->
        blade(name,x,y,z,material,angle,axis,turn,pivot)
    }

    return { int stage, int visibleFruit, int variant = 1 ->
        def model = []
        if (stage < 2) {
            model += [rod('bamboo_lower',8,0,9,7,'wood'), rod('bamboo_upper',8,7,9,6,'wood')]
            model << rod('sprout_stem',7,0,8,stage == 0 ? 3 : 7,'stem')
            model += [foliage('cotyledon_l',4,2,7,-22.5,'z',180,[7,2,8],'leaflet'),
                      foliage('cotyledon_r',7,2,7,22.5,'z',0,[8,2,8],'leaflet')]
            if (stage == 1) model += [foliage('first_leaf_l',2,6,6,-22.5,'z',180,[8,6,8]),
                foliage('first_leaf_r',7,6,7,22.5,'z',0,[8,6,8]),
                foliage('front_leaf',6,4,4,-22.5,'x',90,[7,4,8],'leaflet')]
        } else if (stage == 2) {
            model += [rod('bamboo_lower',8,0,9,7,'wood'), rod('bamboo_upper',8,7,9,5,'wood'),
                rod('vine_lower',7,0,8,7,'stem'), rod('vine_upper',7,7,8,7,'stem')]
            model += [foliage('lower_l',2,5,6,22.5,'z',180,[8,5,8]),
                foliage('lower_front',5,5,2,-22.5,'x',90,[7,5,8]),
                foliage('lower_r',7,5,8,-22.5,'z',0,[8,5,9]),
                foliage('lower_back',6,6,8,22.5,'x',270,[8,6,9]),
                foliage('upper_l',4,13,7,-22.5,'z',180,[8,13,8],'leaflet'),
                foliage('upper_back',7,13,8,-22.5,'x',270,[8,13,8],'leaflet')]
            def groups = [
                fruit(8,5,3,6,5) + [part('fork',[7,10,5],[8,11,8],'stem'),part('twig',[8,10,5],[10,11,6],'stem')],
                fruit(2,8,6,6,5) + [part('twig',[5,13,8],[7,14,9],'stem')],
                fruit(9,10,9,5,4) + [part('fork',[7,13,9],[8,14,12],'stem'),part('twig',[8,13,11],[11,14,12],'stem')]
            ]
            if (variant == 3) {
                model.removeAll { it.name == 'vine_upper' }
                model += [part('bent_vine',[7,7,8],[8,14,9],'stem',-22.5,'z',[7,7,8]),
                          foliage('broad_leaf',4,12,5,-22.5,'x',90,[8,12,9])]
                def large = fruit(8,5,2,6,5).collect { el ->
                    def widen = { p -> [10.5+(p[0]-10.5)*1.42,11+(p[1]-11)*1.24,4.5+(p[2]-4.5)*1.42] }
                    el + [from:widen(el.from),to:widen(el.to)]
                }
                groups[0] = large + [part('fork',[9,11,4],[10,12,9],'stem'),
                    part('twig',[9,11,4],[11,12,5],'stem')]
            }
            groups.take(visibleFruit).eachWithIndex { group, slot ->
                model += group.collect { it + [name:"fruit_${slot+1}_${it.name}".toString()] }
            }
        } else {
            model << part('wilted_stalk',[7,0,8],[8,8,9],'stem',22.5,'z',[7,0,8])
            model += [foliage('curling_tip',3,7,7,-45,'z',180,[5,7,9],'dryLeaf'),
                foliage('wilt_right',5,4,8,-22.5,'z',0,[6,4,9],'dryLeaf'),
                foliage('wilt_front',4,4,3,45,'x',90,[6,4,9],'dryLeaf'),
                foliage('fallen_leaf',8,1,7,-22.5,'y',0,[10,1,9],'dryLeaf')]
        }
        def skin = 'xbgd:block/crops/tomato_plant'
        [textures:[skin:skin,particle:skin],render_type:'minecraft:cutout',elements:model]
    }
}
