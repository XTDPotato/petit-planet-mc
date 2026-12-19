import groovy.json.JsonOutput
import groovy.json.JsonSlurper

return { File output, File growthFile, File plantFile ->
    def json = new JsonSlurper()
    def families = json.parse(growthFile)
    def produce = json.parse(plantFile).findAll { it.category == 'CROP' }.collate(5)
    assert families.size() == produce.size(): 'Crop families and item variants do not match'

    // Vanilla dry farmland must survive between real-world crop days.
    def farmland = new File(output, 'data/minecraft/tags/block/maintains_farmland.json')
    farmland.parentFile.mkdirs()
    farmland.setText(JsonOutput.toJson([replace: false, values: families.collect { "xbgd:${it.id}_crop".toString() }]), 'UTF-8')

    def optional = { String id -> [id: id, required: false] }
    def sharedName = { String id -> id == 'melon' ? 'sweet_melon' : id }
    def familyRef = { String type, String id -> "#c:${type}/${sharedName(id)}".toString() }
    def write = { String path, List values ->
        def file = new File(output, "data/c/tags/item/${path}.json")
        file.parentFile.mkdirs()
        file.setText(JsonOutput.prettyPrint(JsonOutput.toJson([replace: false, values: values.unique()])) + '\n', 'UTF-8')
    }

    def cropAliases = [
        wheat: ['minecraft:wheat'], carrot: ['minecraft:carrot'], potato: ['minecraft:potato'],
        cabbage: ['farmersdelight:cabbage'],
        tomato: ['farmersdelight:tomato', 'kaleidoscope_cookery:tomato'],
        rice: ['farmersdelight:rice', 'kaleidoscope_cookery:rice'],
        pepper: ['kaleidoscope_cookery:red_chili', 'kaleidoscope_cookery:green_chili'],
        eggplant: ['kaleidoscope_chinesefood:eggplant']
    ]
    def seedAliases = [
        wheat: ['minecraft:wheat_seeds'], carrot: ['minecraft:carrot'], potato: ['minecraft:potato'],
        cabbage: ['farmersdelight:cabbage_seeds'],
        tomato: ['farmersdelight:tomato_seeds', 'kaleidoscope_cookery:tomato_seed'],
        rice: ['farmersdelight:rice', 'kaleidoscope_cookery:rice'],
        pepper: ['kaleidoscope_cookery:chili_seed'],
        eggplant: ['kaleidoscope_chinesefood:eggplant_seed']
    ]

    families.eachWithIndex { family, i ->
        String id = family.id
        def variants = produce[i]
        assert variants*.quality == [1, 2, 3, 3, 4] && variants[1].name == family.zh:
            "Unexpected crop items for ${id}"
        def cropItems = variants.collect { "xbgd:${it.id}".toString() }
        write("crops/${sharedName(id)}", cropItems + (cropAliases[id] ?: []).collect(optional))
        write("seeds/${sharedName(id)}", ["xbgd:${id}_seeds".toString()] + (seedAliases[id] ?: []).collect(optional))
    }
    ['crops', 'seeds'].each { type ->
        write(type, families.collect { familyRef(type, it.id) })
        ['chilipepper', 'chili_pepper'].each { alias -> write("${type}/${alias}", [familyRef(type, 'pepper')]) }
    }

    // Keep alternative ingredient tags one-way; broad food tags must not define a crop family.
    write('crops/grain', ['wheat', 'rice'].collect { familyRef('crops', it) })
    write('foods/cabbage', [familyRef('crops', 'cabbage')])
    write('foods/tomato', [familyRef('crops', 'tomato')])
    write('foods/leafy_green', ['#c:foods/cabbage'])
}
