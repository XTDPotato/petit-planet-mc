return { p ->
    def shoot = { String name, int x, int y, int z, int length, Number tilt, String axis, String material ->
        p.box(name,[x,y,z],[x+1,y+length,z+1],material,tilt,axis,[x,y,z])
    }
    def frondPair = { String name, int x, int y, int z, int reach, int width, String material ->
        [p.leaf(name,x-reach+1,y,z-1,reach,width,material,-22.5,'z',[x,y,z]),
         p.leaf(name,x,y,z-1,reach,width,material,22.5,'z',[x,y,z])]
    }
    def nested = { List locations, int count, Closure geometry ->
        locations.take(count).withIndex().collectMany { position, index ->
            p.group(geometry(*position),index+1)
        }
    }

    def wheat = { int stage, int count ->
        def model = []
        def rows = stage < 2 ? [[7,5,10],[4,9,9],[10,10,11]] : [[7,7,11],[3,8,9],[11,8,10]]
        if (stage<2) {
            rows.each { x,z,h ->
                int stemHeight = stage==0 ? 2 : 4
                model += [p.stem('wheat_seedling',x,0,z,stemHeight),
                          p.leaf('cotyledon',x-2,stemHeight,z-1,3,3,'sprout',-22.5,'z',[x,stemHeight,z]),
                          p.leaf('cotyledon',x,stemHeight,z-1,3,3,'sprout',22.5,'z',[x,stemHeight,z])]
                if (stage==1) model << p.leaf('young_blade',x-1,3,z,2,4,'leaf',-45,'x',[x,3,z])
            }
        } else {
            rows.each { x,z,h ->
                model += [p.stem('wheat_stem',x,0,z,h),
                          p.leaf('blade',x-3,2,z,4,2,'leaf',-45,'z',[x,2,z]),
                          p.leaf('blade',x,4,z,4,2,'sprout',45,'z',[x,4,z])]
            }
            model += nested(rows,count) { x,z,h ->
                [p.box('ear_core',[x,h-1,z],[x+1,h+4,z+1],'gold'),
                 p.box('lower_grain',[x-1,h,z],[x+1,h+2,z+1],'gold',22.5,'z',[x,h,z]),
                 p.box('lower_grain',[x,h+1,z],[x+2,h+3,z+1],'gold',-22.5,'z',[x+1,h+1,z]),
                 p.box('upper_grain',[x-1,h+2,z],[x+1,h+4,z+1],'gold',22.5,'z',[x,h+2,z]),
                 p.box('upper_grain',[x,h+2,z],[x+2,h+4,z+1],'gold',-22.5,'z',[x+1,h+2,z]),
                 p.box('front_grain',[x,h+1,z-1],[x+1,h+3,z],'gold',-22.5,'x',[x,h+1,z]),
                 p.box('back_grain',[x,h+1,z+1],[x+1,h+3,z+2],'gold',22.5,'x',[x,h+1,z+1]),
                 p.box('tip_grain',[x-1,h+3,z],[x,h+5,z+1],'gold',-22.5,'z',[x,h+3,z]),
                 p.box('tip_grain',[x+1,h+3,z],[x+2,h+5,z+1],'gold',22.5,'z',[x+1,h+3,z]),
                 p.box('ear_tip',[x,h+4,z],[x+1,h+6,z+1],'gold',-22.5,'z',[x,h+4,z])]
            }
        }
        model
    }

    def rice = { int stage, int count ->
        def model = []
        if (stage<2) {
            [[5,7,22.5],[8,9,-22.5],[10,5,0]].each { x,z,tilt ->
                int length = stage==0 ? 3 : 5
                model += [p.leaf('upright_seed_leaf',x-1,1,z-1,3,length,'sprout',-45,'x',[x,1,z]),
                          shoot('young_rice',x,0,z,length,tilt,'z','stem')]
            }
            if (stage==1) model << p.leaf('new_rice_blade',7,2,8,2,5,'leaf',-45,'x',[8,2,8])
        } else {
            model += [p.stem('central_rice_blade',8,0,8,10),
                      shoot('rice_blade',8,0,8,11,22.5,'z','leaf'),
                      shoot('rice_blade',8,0,8,10,-22.5,'z','leaf'),
                      p.leaf('rice_blade',8,6,5,2,6,'sprout',45,'x',[9,6,9]),
                      p.leaf('rice_blade',7,2,8,3,6,'leaf',-45,'x',[8,2,8])]
            model += nested([[7,8,13,-1],[5,6,9,-1],[11,9,9,1]],count) { x,z,h,side ->
                int left = side<0 ? x-2 : x
                [p.box('panicle_branch',[x,h-4,z],[x+1,h,z+1],'stem',side*-22.5,'z',[x,h-4,z]),
                 p.box('panicle_bend',[left,h-1,z],[left+3,h,z+1],'gold',side*22.5,'z',[x,h-1,z]),
                 p.box('hanging_grain',[left,h-2,z+1],[left+1,h,z+2],'gold'),
                 p.box('hanging_grain',[left+1,h-3,z+1],[left+2,h-1,z+2],'gold',22.5,'z',[left+1,h-1,z+1]),
                 p.box('hanging_grain',[left+2,h-3,z],[left+3,h-1,z+1],'gold'),
                 p.box('outer_grain',[left,h-2,z-1],[left+1,h,z],'gold',-22.5,'x',[left,h-1,z]),
                 p.box('outer_grain',[left+1,h-1,z-1],[left+2,h+1,z],'gold'),
                 p.box('outer_grain',[left+2,h-2,z-1],[left+3,h,z],'gold',22.5,'x',[left+2,h-1,z]),
                 p.box('tip_grain',[left,h-1,z],[left+1,h+1,z+1],'gold',-22.5,'z',[left,h-1,z])]
            }
        }
        model
    }

    def corn = { int stage, int count ->
        def model = []
        int h=[2,12,13][stage]
        model << p.stem('corn_stalk',8,0,8,h)
        model += frondPair('lower_corn_blade',8,2,8,stage==0 ? 4 : 6,stage==0 ? 2 : 3,stage==0 ? 'sprout' : 'leaf')
        if (stage>0) {
            model += [p.leaf('mid_corn_blade',3,6,7,6,3,'leaf',-22.5,'z',[8,6,8]),
                      p.leaf('upper_corn_blade',8,8,7,6,3,'sprout',22.5,'z',[8,8,8]),
                      p.leaf('crown_blade',5,10,8,4,2,'leaf',-45,'z',[8,10,8])]
        }
        if (stage==2) {
            model += [shoot('tassel',8,12,8,4,-22.5,'z','gold'),
                      p.leaf('tassel_spray',5,13,8,4,2,'gold',22.5,'z',[8,13,8]),
                      p.leaf('tassel_spray',8,13,8,4,2,'gold',-22.5,'z',[8,13,8])]
            model += nested([[5,7,8,22.5],[10,8,9,-22.5],[5,5,4,45]],count) { x,z,y,tilt ->
                def pivot = [x+1,y,z+1]
                [p.box('cob',[x,y,z],[x+3,y+4,z+2],'gold',tilt,'z',pivot),
                 p.box('cob_tip',[x+1,y+4,z],[x+3,y+5,z+2],'gold',tilt,'z',pivot),
                 p.box('husk',[x,y,z-1],[x+3,y+2,z],'leaf',tilt,'z',pivot),
                 p.box('husk_edge',[x+2,y,z],[x+3,y+3,z+2],'sprout',tilt,'z',pivot)]
            }
        }
        model
    }

    def garlic = { int stage, int count ->
        def model = []
        def locations = [[7,5,8],[4,9,9],[10,9,10]]
        if (stage<2) {
            locations.each { x,z,h ->
                int len=stage==0 ? 2 : 5
                model += [shoot('garlic_leaf',x,0,z,len,22.5,'z','sprout'),
                          shoot('garlic_leaf',x,0,z,len+1,-22.5,'z','leaf')]
            }
        } else {
            model += nested(locations,count) { x,z,h ->
                [p.box('bulb_base',[x-1,0,z-1],[x+2,1,z+2],'cream'),
                 p.box('bulb_cloves',[x-2,1,z-1],[x+2,3,z+2],'cream'),
                 p.box('bulb_front',[x-1,1,z-2],[x+2,3,z-1],'cream'),
                 p.box('bulb_back',[x-1,1,z+2],[x+2,3,z+3],'cream'),
                 p.box('bulb_neck',[x-1,3,z],[x+1,4,z+2],'cream'),
                 shoot('garlic_leaf',x,4,z,h-4,-22.5,'z','leaf'),
                 shoot('garlic_leaf',x,4,z,h-3,22.5,'z','sprout'),
                 shoot('garlic_leaf',x,4,z,h-4,22.5,'x','leaf')]
            }
        }
        model
    }

    def smallCarrotBlade = { name, x, y, z, width, height, angle, axis = 'z', material = 'small_carrot_leaf' ->
        def joint = [x,y,z]
        def blade = p.leaf(name,x,y,z,width,height,material,angle,axis,joint)
        int low = width.intdiv(2), high = width - low
        boolean front = axis == 'z'
        blade.from = front ? [x-low,y,z] : [x,y,z-low]
        blade.to = front ? [x+high,y+height,z] : [x,y+height,z+high]
        blade.faces = front ? [north:blade.faces.up,south:blade.faces.down] :
                              [west:blade.faces.up,east:blade.faces.down]
        blade
    }

    def carrot = { int stage, int count, int variant = 1 ->
        def model = []
        def roots = [[7,5,10],[4,9,9],[10,9,11]]
        if (stage == 2 && count == 0) {
            // The normal carrot leaves belong to the harvested root. Anchor new foliage in the soil.
            roots.each { x,z,h ->
                model << p.stem('regrowth_stem',x,0,z,h-6,'carrot_stem')
                model += frondPair('regrowth_frond',x,h-6,z,4,3,'carrot_leaf_light')
                model << p.leaf('regrowth_leaf',x-2,h-6,z,5,7,'carrot_leaf',-45,'x',[x,h-6,z])
            }
            return model
        }
        if (stage<2) {
            roots.each { x,z,h ->
                int y=stage==0 ? 2 : 4
                if (variant == 0) {
                    int length = stage == 0 ? 3 : 5
                    model << p.stem('small_carrot_seedling',x,0,z,y,'small_carrot_stem')
                    model += [
                        smallCarrotBlade('small_carrot_upright_frond',x,y,z,3,length,22.5),
                        smallCarrotBlade('small_carrot_side_frond',x,y,z,3,length-1,-22.5)
                    ]
                } else {
                    model << p.stem('carrot_seedling',x,0,z,y,'sprout')
                    model += frondPair('young_carrot_frond',x,y,z,stage==0 ? 3 : 4,2,'sprout')
                    if (stage==1) model << p.leaf('carrot_frond',x-1,4,z-3,3,4,'leaf',45,'x',[x,4,z])
                }
            }
        } else {
            if (variant == 0) {
                def positions = [
                    [[8,8,0]],
                    [[5,7,0],[11,10,1]],
                    [[4,5,0],[12,5,1],[8,11,0]]
                ][count-1]
                model += positions.withIndex().collectMany { position, index ->
                    def (x,z,flip) = position
                    int rootTop = 10
                    def strip = { name, x0, y0, z0, x1, y1, z1 ->
                        def part = p.box(name,[x0,y0,z0],[x1,y1,z1],'small_carrot_root_side')
                        part.faces.each { face, uv ->
                            if (face in ['up','down']) {
                                def row = (rootTop - (face == 'up' ? y1 : y0 + 1)) / 2
                                uv.texture = '#small_carrot_root'
                                uv.uv = [0,row,0.5,row+0.5]
                            } else {
                                uv.uv[1] = (rootTop - y1) / 2
                                uv.uv[3] = (rootTop - y0) / 2
                            }
                        }
                        part
                    }
                    def bevel = { name, low, high -> [
                        strip("${name}_center",x-1,low,z-2,x+1,high,z+2),
                        strip("${name}_left",x-2,low,z-1,x-1,high,z+1),
                        strip("${name}_right",x+1,low,z-1,x+2,high,z+1)
                    ] }
                    def root = [strip('root_tip',x-1,0,z-1,x+1,2,z+1)] +
                            bevel('root_body',2,8) +
                            [strip('root_shoulder',x-1,8,z-1,x+1,rootTop,z+1)]
                    int left = flip == 0 ? 10 : 8
                    int right = flip == 0 ? 8 : 10
                    root += [
                        p.stem('small_carrot_leaf_stem',x,9,z,2,'small_carrot_stem'),
                        smallCarrotBlade('small_carrot_left_leaf',x,rootTop,z,4,left,22.5),
                        smallCarrotBlade('small_carrot_right_leaf',x,rootTop,z,4,right,-22.5),
                        smallCarrotBlade('small_carrot_front_leaf',x,rootTop,z,3,5,-45,'x','small_carrot_leaf_dark')
                    ]
                    p.group(root,index+1)
                }
                return model
            }
            boolean abundant = variant == 3
            def plantings = [[[8,8,0]], [[4,9,0],[11,7,1]], [[8,4,1],[4,11,0],[11,10,1]]]
            model += nested(plantings[count-1],count) { x,z,flip ->
                // Each band has clipped corners so the silhouette stays round from both diagonals.
                def bands = abundant ? [[2,1,2],[3,2,2],[4,2,4],[3,1,2],[2,1,1]] :
                        [[1,0,1],[2,1,2],[3,1,3],[2,1,1],[1,0,1]]
                int top = bands.collect { it[2] }.sum()
                int y = 0
                def root = []
                bands.eachWithIndex { band, index ->
                    def (r, inset, height) = band
                    int next = y + height
                    def strip = { suffix, x0, z0, x1, z1 ->
                        def part = p.box("root_${index}_${suffix}",[x0,y,z0],[x1,next,z1],'carrot_root')
                        part.faces.each { face, uv ->
                            if (face in ['north','east','south','west']) {
                                uv.uv[1] = (top - next) / 2
                                uv.uv[3] = (top - y) / 2
                            }
                        }
                        root << part
                    }
                    strip('middle',x-r+inset,z-r,x+r-inset,z+r)
                    if (inset) {
                        strip('west',x-r,z-r+inset,x-r+inset,z+r-inset)
                        strip('east',x+r-inset,z-r+inset,x+r,z+r-inset)
                    }
                    y = next
                }
                int joint = top + 1
                int width = abundant ? 7 : 5
                int wing = abundant ? 7 : 5
                int main = abundant || flip == 0 ? 8 : 7
                int lean = flip == 0 ? -45 : 45
                int wingX = flip == 0 ? x : x-wing
                root + [
                    p.stem('leaf_stem',x,top-1,z,3,'carrot_stem'),
                    p.leaf('tall_leaf',x-width.intdiv(2),joint,z, width,main,'carrot_leaf',-45,'x',[x,joint,z]),
                    p.leaf('outer_leaf',wingX,joint,z-2,wing,5,'carrot_leaf_light',
                            -lean,'z',[x,joint,z],flip == 0 ? 90 : 270),
                    p.leaf('low_leaf',x-width.intdiv(2),joint,z-wing,width,wing,'carrot_leaf',
                            22.5,'x',[x,joint,z],180)
                ]
            }
        }
        model
    }

    def potato = { int stage, int count ->
        def model = []
        int height=[2,8,10][stage]
        model << p.stem('potato_stem',8,0,8,height)
        model += frondPair('potato_leaf_pair',8,stage==0 ? 2 : 4,8,stage==0 ? 4 : 6,3,'leaf')
        if (stage>0) {
            model += frondPair('potato_leaf_pair',8,7,8,5,3,'leaf')
            model += [p.leaf('potato_leaflet',6,5,4,4,5,'leaf',22.5,'x',[8,5,8]),
                      p.leaf('potato_leaflet',7,5,8,4,5,'sprout',-22.5,'x',[8,5,8])]
        }
        if (stage==2) {
            model += [p.leaf('potato_flower',7,10,7,3,3,'cream'),
                      p.box('potato_flower_center',[8,10,8],[9,11,9],'gold')]
            model += nested([[7,4,6,4,-22.5],[3,8,5,4,22.5],[9,10,5,3,0]],count) { x,z,w,d,angle ->
                def pivot = [x+2,1,z+1]
                [p.box('tuber_base',[x+1,0,z+1],[x+w-1,1,z+d-1],'tuber',angle,'y',pivot),
                 p.box('tuber_body',[x,1,z+1],[x+w,3,z+d-1],'tuber',angle,'y',pivot),
                 p.box('tuber_front',[x+1,1,z],[x+w-1,3,z+1],'tuber',angle,'y',pivot),
                 p.box('tuber_back',[x+1,1,z+d-1],[x+w-1,3,z+d],'tuber',angle,'y',pivot),
                 p.box('tuber_crown',[x+1,3,z+1],[x+w-1,4,z+d-1],'tuber',angle,'y',pivot)]
            }
        }
        model
    }

    [wheat:wheat,rice:rice,corn:corn,garlic:garlic,carrot:carrot,potato:potato]
}
