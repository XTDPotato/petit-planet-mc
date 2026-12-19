import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.awt.image.BufferedImage
import java.util.zip.ZipFile
import javax.imageio.ImageIO

return { File output, File tooling, File minecraftTextures ->
    def assets = new File(output, 'assets/xbgd')
    def write = { path, value ->
        def f = new File(assets, path)
        f.parentFile.mkdirs()
        f.setText(JsonOutput.toJson(value), 'UTF-8')
    }
    def png = { path, BufferedImage pixels ->
        def f = new File(assets, "textures/${path}.png")
        f.parentFile.mkdirs()
        ImageIO.write(pixels, 'png', f)
    }
    [
        quick_root_fertilizer: [0x355b3e,0x78a44e],
        quality_fertilizer: [0x604367,0xb286b8],
        yield_fertilizer: [0x894d27,0xe1a13b]
    ].each { id, colors ->
        def icon = new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB)
        def brush = icon.createGraphics()
        def rect = { color, x, y, w, h ->
            brush.color = new java.awt.Color(color)
            brush.fillRect(x,y,w,h)
        }
        rect(0x544337,6,1,4,3)
        rect(0xc19b6e,6,1,4,2)
        rect(colors[0],5,4,6,1)
        rect(colors[0],4,5,8,9)
        rect(colors[0],5,14,6,1)
        rect(colors[1],5,6,5,7)
        rect(0xf2e4bd,5,8,6,4)
        rect(colors[0],7,9,2,2)
        brush.dispose()
        png("item/crops/${id}", icon)
        write("models/item/${id}.json", [parent:'minecraft:item/generated',
                textures:[layer0:"xbgd:item/crops/${id}".toString()]])
    }
    def palette = [soil: [0x63351e,0x85502c,0xb47136], leaf: [0x36751e,0x599931,0x86be3c],
                   sprout: [0x69a629,0x91c936,0xb6de45], stem: [0x2d5420,0x487632,0x69923b],
                   stake: [0x79582e,0x9d7941,0xb79a5a], red: [0xb32d20,0xe64d2c,0xf77843],
                   gold: [0xbc812e,0xe4b23d,0xffd557], dry: [0x5f512c,0x837044,0xa48c53],
                   orange: [0xbd571f,0xea8732,0xffad42], cream: [0xa99168,0xd8c49a,0xf5e4c4],
                   purple: [0x502449,0x773d70,0x9b5c91], blue: [0x283961,0x455a96,0x6d82b4],
                   lime: [0x617c2f,0x95aa4b,0xc4c479], pink: [0xa32e55,0xd64b74,0xf57198],
                   tuber: [0x79512c,0xad7841,0xd6a457]]

    def cube = { from, to, material, angle = 0, axis = 'z', pivot = null ->
        def faces = ['north','south','east','west','up','down'].collectEntries {
            [(it): [texture: "#${material}".toString(), uv: [0,0,16,16]]]
        }
        def part = [from: from, to: to, faces: faces]
        if (angle) part.rotation = [origin: pivot ?: [8,from[1],8], axis: axis, angle: angle]
        part
    }
    def shell = new GroovyShell()
    def tomato = shell.evaluate(new File(tooling,'tomato-crop-art.groovy'))(cube,png)
    def art = shell.evaluate(new File(tooling,'growing-crop-materials.groovy'))(cube,png)
    def models = ['field-crop-art','low-crop-art','vine-crop-art'].collectEntries { script ->
        shell.evaluate(new File(tooling,"${script}.groovy"))(art)
    }
    def produce = [passion_fruit:'purple', melon:'lime', potato:'tuber', pineapple:'gold', cabbage:'sprout',
                   pepper:'red', corn:'gold', strawberry:'red', cucumber:'lime', carrot:'orange',
                   eggplant:'purple', garlic:'cream', dragon_fruit:'pink', blueberry:'blue', wheat:'gold',
                   tomato:'red', rice:'gold']
    def crops = new JsonSlurper().parse(new File(output, 'xbgd-crop-growth.json'))
    assert models.keySet() == (crops*.id - 'tomato').toSet(): 'Crop definitions do not match catalog'
    def cropModel = { elements, particle ->
        def keys = elements.collectMany { it.faces.values()*.texture }.collect { it.substring(1) }.toSet()
        def textures = [particle:particle]
        keys.each { key -> textures[key] = art.textures[key] ?: { throw new IllegalArgumentException("Unknown texture ${key}") }() }
        [textures:textures,render_type:'minecraft:cutout',elements:elements]
    }
    def withered = 'crops/withered'
    def fixed = { part -> part.name ==~ /^(soil|bamboo|stake|trellis|support)_.*/ }
    def vanillaSoil = [:]
    new ZipFile(minecraftTextures).withCloseable { archive ->
        ['farmland','farmland_moist'].each { texture ->
            def entry = archive.getEntry("assets/minecraft/textures/block/${texture}.png")
            assert entry: "Missing Minecraft farmland texture: ${texture}"
            archive.getInputStream(entry).withCloseable { stream ->
                vanillaSoil["minecraft:block/${texture}".toString()] = ImageIO.read(stream)
            }
        }
    }
    png('block/crops/farmland', vanillaSoil['minecraft:block/farmland'])
    png('block/crops/farmland_moist', vanillaSoil['minecraft:block/farmland_moist'])
    def bedrock = shell.evaluate(new File(tooling,'crop-bedrock-export.groovy'))(assets,write,png,fixed,vanillaSoil)
    def sparkle = new BufferedImage(32,32,BufferedImage.TYPE_INT_ARGB)
    for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) {
        double u = Math.abs(x - 15.5) / 15.5, v = Math.abs(y - 15.5) / 15.5
        double radius = Math.sqrt(u*u + v*v)
        double shape = Math.sqrt(u / .83) + Math.sqrt(v / .94)
        int halo = (int)(58 * Math.pow(Math.max(0, 1 - radius), 2.1))
        int core = (int)(255 * Math.clamp((1.19 - shape) * 5, 0d, 1d))
        int alpha = Math.max(halo, core)
        if (alpha > 0) sparkle.setRGB(x,y,(alpha << 24) | (core >= 140 ? 0xfff7b5 : 0xffba36))
    }
    png('particle/crop_sparkle',sparkle)
    write('particles/crop_sparkle.json',[textures:['xbgd:crop_sparkle']])
    def variantArt = { model, int variant ->
        if (variant == 1) return model
        def groups = model.elements.groupBy { part ->
            def m = part.name =~ /^fruit_(\d+)_/
            m.find() ? m.group(1) : ''
        }
        def shape = [[0.78,0.78,0.78],[],[0.85,1.20,0.85],[1.30,1.18,1.30],[1.18,1.44,1.18]][variant]
        def parts = groups.values().collectMany { group ->
            def fruit = group.findAll { it.name ==~ /^fruit_\d+_.*/ && !(it.name ==~ /.*(stem|twig|fork|vine|branch|peduncle|stalk).*/) }
            if (!fruit) return group
            def pivot = (0..2).collect { i ->
                def low = fruit.collect { it.from[i] }.min()
                def high = fruit.collect { it.to[i] }.max()
                i == 1 ? high : (low + high) / 2
            }
            def map = { point -> (0..2).collect { i ->
                Math.round((pivot[i] + (point[i] - pivot[i]) * shape[i]).doubleValue() * 4) / 4
            }}
            group.collect { part ->
                if (!fruit.contains(part)) return part
                def changed = part + [from:map(part.from),to:map(part.to)]
                if (part.rotation) changed.rotation = part.rotation + [origin:map(part.rotation.origin)]
                changed
            }
        }
        model + [elements:parts]
    }
    def weakArt = { model ->
        def snap = { value -> Math.rint(value * 2d) / 2d }
        def shrink = { point, factor -> [
                snap(8 + (point[0] - 8) * factor),
                snap(point[1] * factor),
                snap(8 + (point[2] - 8) * factor)
        ] }
        def elements = model.elements.collect { part ->
            if (part.name ==~ /^(soil|bamboo|stake|trellis|support)_.*/) return part
            def changed = part + [from:shrink(part.from,0.78), to:shrink(part.to,0.78)]
            if (part.rotation) changed.rotation = part.rotation + [origin:shrink(part.rotation.origin,0.78)]
            changed
        }
        // Keep each fruit cluster together while reducing its size with the plant.
        elements.groupBy { part ->
            def match = part.name =~ /^fruit_(\d+)_/
            match.find() ? match.group(1) : ''
        }.each { groupId, group ->
            if (!groupId) return
            def bounds = (0..2).collect { axis -> [
                    group.collect { it.from[axis] }.min(),
                    group.collect { it.to[axis] }.max()
            ] }
            def center = bounds.collect { (it[0] + it[1]) / 2d }
            def compact = { point -> (0..2).collect { axis ->
                snap(center[axis] + (point[axis] - center[axis]) * 0.90)
            }}
            group.each { part ->
                part.from = compact(part.from)
                part.to = compact(part.to)
                if (part.rotation) part.rotation = part.rotation + [origin:compact(part.rotation.origin)]
            }
        }
        model + [elements:elements]
    }
    def writeCrop = { name, model ->
        def anchored = model.elements.collect { part ->
            if (part.from[1] != 0 || part.to[1] <= 0) return part
            // Roots reach the lowered farmland surface and are buried on full-height wild soil.
            part + [from:[part.from[0],-1,part.from[2]]]
        }
        write("models/block/${name}.json", model + [elements:anchored.findAll(fixed)])
        write("models/block/${name}_plant.json", model + [elements:anchored.findAll { !fixed(it) }])
        bedrock(name, model + [elements:anchored])
    }
    def surface = { String texture, height ->
        [name:"soil_${texture}".toString(),from:[0,height,0],to:[16,height,16],
         faces:[up:[texture:"#${texture}".toString(),uv:[0,0,16,16]]]]
    }
    def soils = [false,true].collectMany { watered ->
        String tone = watered ? 'wet' : 'dry'
        String top = watered ? 'xbgd:block/crops/farmland_moist' : 'xbgd:block/crops/farmland'
        def grains = new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB)
        def colors = watered ? [0xff93714d,0xff67462d] : [0xffb29365,0xff785433]
        [[2,1],[10,2],[13,3],[5,4],[9,6],[1,7],[13,8],[4,9],[8,11],[12,12],[3,13],[9,14]].eachWithIndex { pixel, index ->
            def (x,y) = pixel
            grains.setRGB(x,y,colors[0] as int)
            if (index % 3 != 1) grains.setRGB(x,y + 1,colors[1] as int)
        }
        png("block/crops/fertilizer_grains_${tone}",grains)
        [false,true].collect { fed ->
            String name = "crops/plot_${tone}_${fed ? 'fed' : 'plain'}"
            def textures = [particle:top,top:top]
            // Farmland's top is one model pixel below the crop origin.
            def elements = [surface('top',-0.875)]
            if (fed) {
                textures.grains = "xbgd:block/crops/fertilizer_grains_${tone}".toString()
                elements << surface('grains',-0.75)
            }
            def model = [textures:textures,render_type:'minecraft:cutout',elements:elements]
            write("models/block/${name}.json",model)
            bedrock(name,model)
            [when:[wild:'false',watered:watered.toString(),fed:fed ? 'true|quality|yield' : 'false'],
             apply:[model:"xbgd:block/${name}".toString()]]
        }
    }
    def wiltedPlant = [
        art.stem('short_stem',7,0,8,4,'wilt_stem'),
        art.box('bent_stem',[7,4,8],[8,8,9],'wilt_stem',22.5,'z',[7,4,8]),
        art.leaf('bent_tip',4,7,4,4,5,'wilt_leaf',45,'x',[6,7,8]),
        art.leaf('drooping_left',3,4,7,5,3,'wilt_leaf',22.5,'z',[7,4,8],270),
        art.leaf('drooping_right',7,5,7,5,3,'wilt_leaf',-22.5,'z',[7,5,8],90),
        art.leaf('drooping_front',6,3,4,3,5,'wilt_leaf',-22.5,'x',[7,3,8]),
        art.leaf('fallen_leaf',9,1,3,3,5,'wilt_leaf',22.5,'x',[10,1,8],180)
    ]
    writeCrop(withered, cropModel(wiltedPlant,art.textures.dry_soil))
    def wiltedIcon = cropModel(wiltedPlant + [
            art.box('root_ball',[4,0,5],[12,3,11],'dry_soil'),
            art.box('roots',[5,3,6],[11,4,10],'dry_soil')
    ],art.textures.dry_soil)
    wiltedIcon.display = [gui:[rotation:[22,-30,0],translation:[0,4,0],scale:[1.35,1.35,1.35]]]
    write('models/item/withered_crop.json',wiltedIcon)
    crops.each { crop ->
        String id = crop.id
        write("models/item/withered_${id}.json",[parent:'xbgd:item/withered_crop'])
        def variants = ['stage=3': [model: "xbgd:block/${withered}".toString()]]
        def modelFor = { index, count, variant = 1 ->
            if (id == 'tomato') return tomato(index,count)
            def elements = id == 'carrot' ? models[id](index,count,variant) : models[id](index,count)
            def groups = elements.collect { it.name =~ /^fruit_(\d+)_/ }.findAll { it.find() }.collect { it.group(1).toInteger() }.toSet()
            assert groups == (count == 0 ? [] : (1..count).toList()).toSet(): "Wrong fruit groups for ${id} stage ${index}, fruits ${count}"
            cropModel(elements,art.textures.particle)
        }
        def smallModelFor = { index, count ->
            def model = modelFor(index,count,0)
            id == 'carrot' ? model : weakArt(model)
        }
        ['sprout','growing'].eachWithIndex { stage, index ->
            writeCrop("crops/${id}_small_${stage}".toString(), smallModelFor(index,0))
        }
        (1..3).each { count ->
            writeCrop("crops/${id}_small_ripe_${count}".toString(), smallModelFor(2,count))
        }
        writeCrop("crops/${id}_small_withered".toString(), weakArt(cropModel(wiltedPlant,art.textures.particle)))
        ['sprout','growing','ripe'].eachWithIndex { stage, index ->
            def name = "crops/${id}_${stage}"
            if (stage == 'ripe') {
                (0..4).each { variant ->
                    (1..3).each { count ->
                        int shown = variant in [1,2] ? count : 1
                        def ripeModel = "${name}_${variant}_${shown}"
                        if (count == shown) {
                            def model = variant == 0 ? smallModelFor(index,shown) :
                                    id == 'tomato' && variant == 3 ? tomato(index,shown,variant) :
                                    id == 'carrot' && variant == 3 ? modelFor(index,shown,variant) :
                                    variantArt(modelFor(index,shown),variant)
                            writeCrop(ripeModel, model)
                        }
                        variants["stage=${index},fruit_count=${count},fruit_variant=${variant}".toString()] =
                                [model: "xbgd:block/${ripeModel}".toString()]
                    }
                }
            } else {
                writeCrop(name, modelFor(index,0))
                variants["stage=${index}".toString()] = [model: "xbgd:block/${name}".toString()]
            }
        }
        if (crop.harvests > 1) {
            def bare = modelFor(2, 0)
            assert bare.elements.any { !fixed(it) } && !bare.elements.any { it.name.startsWith('fruit_') } : id
            writeCrop("crops/${id}_regrowing".toString(), bare)
            variants['stage=4'] = [model: "xbgd:block/crops/${id}_regrowing".toString()]
        } else {
            variants['stage=4'] = variants['stage=1']
        }
        def modelsByStage = variants.collect { key, model ->
            [when:key.split(',').collectEntries { value -> value.split('=') as List },
             apply:model]
        }
        write("blockstates/${id}_crop.json", [multipart:modelsByStage + soils])
        def icon = new BufferedImage(32,32,BufferedImage.TYPE_INT_ARGB)
        def brush = icon.createGraphics()
        def color = { int rgb -> brush.color = new java.awt.Color(rgb) }
        color(0x855124); brush.fillPolygon([6,9,12,20,23,26,26,22,10,6] as int[], [15,10,8,8,10,15,25,29,29,25] as int[],10)
        color(0xe8a33f); brush.fillPolygon([7,10,13,19,22,25,25,21,11,7] as int[], [15,10,8,8,10,15,24,27,27,24] as int[],10)
        color(0xb37130); brush.fillRect(10,4,12,5)
        color(0xf5c466); brush.fillRect(9,3,14,2)
        color(0x47852c); brush.fillRect(10,8,12,2); brush.fillOval(9,11,14,14)
        color(0xfff4c1); brush.fillOval(11,13,10,10)
        if (!(id in ['wheat','rice'])) {
            color(palette[produce[id]][1]); brush.fillOval(12,15,8,7)
            color(0x548931); brush.fillRect(15,14,3,3)
        } else {
            color(0xa97832); brush.fillRect(15,15,2,7)
            color(0xe7b640); brush.fillRect(13,16,6,2); brush.fillRect(14,19,5,2)
        }
        brush.dispose()
        png("item/crops/${id}_seeds", icon)
        write("models/item/${id}_seeds.json", [parent: 'minecraft:item/generated', textures: [layer0: "xbgd:item/crops/${id}_seeds".toString()]])
    }
    ['zh_cn','en_us'].each { locale ->
        def path = "lang/${locale}.json"
        def labels = new JsonSlurper().parse(new File(assets,path))
        labels['settings.xbgd.crop_fx'] = locale == 'zh_cn' ? '\u4f5c\u7269\u7279\u6548\uff1a%s \u683c' : 'Crop Effects: %s blocks'
        labels['settings.xbgd.crop_fx_off'] = locale == 'zh_cn' ? '\u4f5c\u7269\u7279\u6548\uff1a\u5173\u95ed' : 'Crop Effects: Off'
        crops.each { crop ->
            labels["item.xbgd.${crop.id}_seeds".toString()] = locale == 'zh_cn' ? "${crop.zh}\u79cd\u5b50".toString() : "${crop.en} Seeds".toString()
            labels["block.xbgd.${crop.id}_crop".toString()] = locale == 'zh_cn' ? "${crop.zh}\u682a".toString() : "${crop.en} Plant".toString()
        }
        write(path, labels)
    }
}
