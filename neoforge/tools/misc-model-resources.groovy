import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.util.Base64

return { File source, File destination, File catalog, Map inventoryNames ->
    def json = new JsonSlurper()
    def read = { File file -> json.parse(file, 'UTF-8') }
    def write = { File file, data ->
        file.parentFile.mkdirs()
        file.setText(JsonOutput.toJson(data), 'UTF-8')
    }
    def assets = new File(destination, 'assets/xbgd')
    def itemModels = new File(assets, 'models/item')
    def labels = ['zh_cn', 'en_us'].collectEntries { locale ->
        [(locale): read(new File(assets, "lang/${locale}.json"))]
    }
    def itemTags = [:].withDefault { [] }
    def entries = read(catalog)
    def files = source.listFiles().findAll { it.name.endsWith('.json') && !it.name.endsWith('_v2.json') }
    if (files.collect { it.name }.toSet() != entries.collect { "${it.zh}.json".toString() }.toSet()
            || entries*.id.toSet().size() != entries.size()) {
        throw new IllegalArgumentException('The misc item catalog must map each low-detail Blockbench source to one item ID.')
    }

    def bake = { File file, String name ->
        def project = read(file)
        def texture = project.textures.size() == 1 ? project.textures[0] : null
        String prefix = 'data:image/png;base64,'
        if (project.meta.model_format != 'bedrock' || !texture?.source?.startsWith(prefix)
                || project.groups.any { group -> group.rotation.any { it != 0 } }) {
            throw new IllegalArgumentException("Unsupported Bedrock project in ${file.name}: expected one embedded texture and unrotated groups.")
        }
        def width = texture.uv_width ?: project.resolution.width
        def height = texture.uv_height ?: project.resolution.height
        def coordinates = { p -> [p[0] + 8, p[1], p[2] + 8] }
        def elements = project.elements.collect { cube ->
            if (cube.type != 'cube' || cube.box_uv || cube.inflate) {
                throw new IllegalArgumentException("Unsupported element ${cube.name} in ${file.name}")
            }
            def faces = cube.faces.findAll { side, face -> face.texture != null }.collectEntries { side, face ->
                if (face.texture != 0) throw new IllegalArgumentException("Invalid texture index for ${cube.name} in ${file.name}")
                def uv = face.uv.withIndex().collect { value, i -> value * 16 / (i % 2 == 0 ? width : height) }
                def result = [texture: '#skin', uv: uv]
                if (face.rotation) result.rotation = face.rotation
                [(side): result]
            }
            def result = [name: cube.name, from: coordinates(cube.from), to: coordinates(cube.to), faces: faces]
            def axes = (0..2).findAll { cube.rotation && cube.rotation[it] != 0 }
            if (axes) {
                def angle = cube.rotation[axes[0]]
                if (axes.size() != 1 || !(angle in [-45, -22.5, 22.5, 45])) {
                    throw new IllegalArgumentException("Unsupported rotation for ${cube.name} in ${file.name}: ${cube.rotation}")
                }
                result.rotation = [angle: angle, axis: 'xyz'[axes[0]], origin: coordinates(cube.origin)]
            }
            result
        }
        def skin = new File(assets, "textures/item/misc/${name}.png")
        skin.parentFile.mkdirs()
        skin.bytes = Base64.decoder.decode(texture.source.substring(prefix.length()))
        write(new File(itemModels, "misc/${name}.json"), [
            gui_light: 'front', textures: [skin: "xbgd:item/misc/${name}", particle: '#skin'], elements: elements,
            display: [gui: [rotation: [30, 225, 0], translation: [0, 2, 0], scale: [1, 1, 1]]]
        ])
        [parent: "xbgd:item/misc/${name}".toString()]
    }

    entries.each { entry ->
        String name = inventoryNames.find { key, id -> id == entry.id }?.key ?: entry.id
        def classic = entry.customModel ? [parent: "xbgd:item/misc/${name}".toString()]
                : bake(new File(source, "${entry.zh}.json"), name)
        def detailSource = new File(source, "${entry.zh}_v2.json")
        def target = new File(itemModels, "${name}.json")
        def old = entry.existing ? read(target) : null
        def model = old?.loader == 'neoforge:separate_transforms' ? old : [
            loader: 'neoforge:separate_transforms', gui_light: 'front',
            textures: [particle: "xbgd:item/misc/${name}"], perspectives: [gui: classic]
        ]
        def detailed = detailSource.isFile() ? bake(detailSource, "${name}_v2")
                : old?.loader == 'neoforge:separate_transforms' ? old.base : old
        if (detailed?.loader == 'xbgd:item_style') detailed = detailed.detailed
        model.base = detailed ? [loader: 'xbgd:item_style', classic: classic, detailed: detailed] : classic
        write(target, model)
        if (name != entry.id) write(new File(itemModels, "${entry.id}.json"), model)

        if (!entry.existing) {
            labels.zh_cn["item.xbgd.${entry.id}".toString()] = entry.zh
            labels.en_us["item.xbgd.${entry.id}".toString()] = entry.en
            def category = entry.tag ?: 'gathering/materials'
            def group = category.split('/')[0]
            [group, category].each { itemTags[it].add("xbgd:${entry.id}".toString()) }
        }
    }
    labels.each { locale, data -> write(new File(assets, "lang/${locale}.json"), data) }
    itemTags.each { tag, values ->
        def file = new File(destination, "data/xbgd/tags/item/backpack/materials/${tag}.json")
        def data = file.isFile() ? read(file) : [values: []]
        data.values = (data.values + values).unique()
        write(file, data)
    }
}
