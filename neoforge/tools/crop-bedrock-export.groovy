import java.awt.image.BufferedImage
import javax.imageio.ImageIO

return { File assets, write, png, fixed, Map textureSources ->
    def sources = new LinkedHashMap(textureSources)
    return { String name, model ->
        def tiles = [:]
        def bones = [base: [], plant: []]
        def coordinates = { p -> [p[0]-8,p[1],8-p[2]] }
        model.elements.each { part ->
            def size = (0..2).collect { part.to[it] - part.from[it] }
            def cube = [origin:coordinates([part.from[0],part.from[1],part.to[2]]),size:size]
            def uv = [:]
            part.faces.each { direction, face ->
                def id = model.textures[face.texture.substring(1)]
                def image = sources.computeIfAbsent(id) {
                    ImageIO.read(new File(assets, 'textures/' + id.substring('xbgd:'.length()) + '.png'))
                }
                def bounds = face.uv.withIndex().collect { value, index ->
                    (value * (index % 2 == 0 ? image.width : image.height) / 16) as int
                }
                int rotation = face.rotation ?: 0
                def tile = [id, bounds, rotation]
                if (!tiles.containsKey(tile)) {
                    int w = (bounds[2] - bounds[0]).abs(), h = (bounds[3] - bounds[1]).abs()
                    assert w > 0 && h > 0 && bounds.min() >= 0 && [bounds[0],bounds[2]].max() <= image.width &&
                            [bounds[1],bounds[3]].max() <= image.height: "Bad UV in ${name}: ${bounds}"
                    def region = new BufferedImage(rotation % 180 ? h : w, rotation % 180 ? w : h, BufferedImage.TYPE_INT_ARGB)
                    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                        int u = bounds[0] + (bounds[2] > bounds[0] ? x : -x - 1)
                        int v = bounds[1] + (bounds[3] > bounds[1] ? y : -y - 1)
                        def (a,b) = [[x,y],[h-1-y,x],[w-1-x,h-1-y],[y,w-1-x]][rotation.intdiv(90)]
                        region.setRGB(a,b,image.getRGB(u,v))
                    }
                    tiles[tile] = [image:region, u:0, v:0]
                }
                def side = [north:'south',south:'north'][direction] ?: direction
                uv[side] = tiles[tile]
            }
            cube.uv = uv
            if (part.rotation) {
                cube.pivot = coordinates(part.rotation.origin)
                cube.rotation = ['x','y','z'].collect { axis ->
                    axis == part.rotation.axis ? (axis == 'z' ? part.rotation.angle : -part.rotation.angle) : 0
                }
            }
            def fruit = part.name =~ /^fruit_(\d+)_/
            def bone = fixed(part) ? 'base' : (fruit.find() ? 'fruit_' + fruit.group(1) : 'plant')
            if (!bones.containsKey(bone)) bones[bone] = []
            bones[bone] << cube
        }
        int u = 1, v = 1, row = 0, width = 128
        tiles.values().sort { -it.image.height }.each { tile ->
            if (u + tile.image.width + 1 > width) { u = 1; v += row; row = 0 }
            tile.u = u; tile.v = v
            u += tile.image.width + 2
            row = Math.max(row, tile.image.height + 2)
        }
        int height = 16
        while (height < v + row) height *= 2
        def atlas = new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB)
        def brush = atlas.createGraphics()
        tiles.values().each { brush.drawImage(it.image,it.u,it.v,null) }
        brush.dispose()
        bones.values().flatten().each { cube ->
            cube.uv = cube.uv.collectEntries { side, tile ->
                int w = tile.image.width, h = tile.image.height
                // Bedrock's horizontal faces start at the opposite end of the UV rectangle.
                def points = side == 'up' ? [[tile.u + w,tile.v + h],[-w,-h]] :
                        side == 'down' ? [[tile.u + w,tile.v],[-w,h]] : [[tile.u,tile.v],[w,h]]
                [(side):[uv:points[0],uv_size:points[1]]]
            }
        }
        png("bedrock/${name}",atlas)
        def description = [identifier:"geometry.xbgd.${name.replace('/','.')}".toString(),
                texture_width:width,texture_height:height,visible_bounds_width:2,
                visible_bounds_height:2,visible_bounds_offset:[0,0.5,0]]
        def groups = bones.collect { nameOfBone,cubes ->
            def bone = [name:nameOfBone,pivot:[0,0,0],cubes:cubes]
            if (nameOfBone.startsWith('fruit_')) bone.parent = 'plant'
            bone
        }
        write("bedrock/${name}.geo.json", [format_version:'1.12.0','minecraft:geometry':[[description:description,bones:groups]]])
    }
}
