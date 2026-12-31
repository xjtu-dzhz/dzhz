# 校区简图数据生成：OpenStreetMap → shared/model/src/commonMain/kotlin/com/xjtu/toolbox/campusmap/CampusMapsGenerated.kt
# 推荐先下载五个校区的宽幅 OSM 数据（核心校区外扩约 650–800m）到 <osm_dir>/（bbox 为 minLon,minLat,maxLon,maxLat，请附带 User-Agent）：
#   xingqing.osm      108.9670,34.2355,108.9950,34.2590
#   yanta.osm         108.9220,34.2095,108.9490,34.2300
#   qujiang.osm       108.9855,34.2158,109.0066,34.2352
#   chuangxingang.osm 108.6290,34.2360,108.6680,34.2700
#   suzhou.osm        120.7315,31.2615,120.7505,31.2776
# 再运行：python tools/gen-campus-map.py <输出 .kt 路径> [osm_dir]
# 数据 © OpenStreetMap contributors，ODbL 1.0。
import io
import math
import os
import re
import sys
import xml.etree.ElementTree as ET

CAMPUS = [
    # (文件名, 显示名, Kotlin 函数前缀, 边界定义)
    ('xingqing', '兴庆校区', 'xingqing', ('rel', '17568632')),
    ('yanta', '雁塔校区', 'yanta', ('rel', '17568634')),
    ('qujiang', '曲江校区', 'qujiang', ('way', '379517666')),
    ('chuangxingang', '创新港校区', 'chuangxingang', ('way', '492791467')),
    ('suzhou', '苏州校区', 'suzhou', ('box', (31.2683, 120.7395, 31.2708, 120.7425))),
]

# 校外教学/医疗/公寓附属区域，仅允许收录相关建筑或明确的白名单对象
EXTRA_ZONES = {
    'yanta': [
        # 一附院院区（含科教楼 w1411003625）
        (34.2202, 108.9322, 34.2238, 108.9368),
    ],
    'chuangxingang': [
        # 创新港南区公寓 + 东/西侧运动区 + 创新港医院
        (34.2425, 108.6365, 34.2468, 108.6552),
        (34.2525, 108.6558, 34.2572, 108.6602),
        (34.2570, 108.6442, 34.2602, 108.6472),
    ],
}

ROAD = {
    'footway', 'path', 'service', 'residential', 'pedestrian',
    'living_street', 'steps', 'unclassified', 'tertiary', 'cycleway', 'track',
}
MAIN_ROAD = {
    'trunk', 'primary', 'secondary', 'tertiary', 'residential',
    'unclassified', 'living_street', 'pedestrian',
}
OUTER_MAIN_ROAD = {
    'motorway', 'motorway_link', 'trunk', 'trunk_link',
    'primary', 'primary_link', 'secondary', 'secondary_link',
    'tertiary', 'tertiary_link',
}
OUTER_MINOR_ROAD = {
    'residential', 'unclassified', 'living_street', 'service',
}
# 跳过过于细碎的内部服务道（outer 只收 residential/unclassified/living_street）
OUTER_MINOR_KEEP = {'residential', 'unclassified', 'living_street'}

PARK_LEISURE = {'park', 'garden', 'nature_reserve', 'recreation_ground'}
PARK_LANDUSE = {'park', 'forest', 'grass', 'meadow', 'recreation_ground', 'greenfield'}
PARK_NATURAL = {'wood', 'scrub'}
WATER_LANDUSE = {'reservoir', 'basin'}
WATER_WATERWAY = {'riverbank', 'dock'}

OUTER_BUFFER_M = 780.0
OUTER_LABEL_BUFFER_M = 700.0
SUBWAY_BUFFER_M = 880.0
OUTER_BLDG_BUFFER_M = 400.0
OUTER_BLDG_MIN_SPAN_M = 18.0
MAX_OUTER_MINOR = 240
MAX_OUTER_PARKS = 60
MAX_OUTER_WATER = 30
MAX_OUTER_BUILDINGS = 260
MAX_OUTER_ROAD_NAMES = 28


def enc_num(v):
    v = ~(v << 1) if v < 0 else (v << 1)
    s = ''
    while v >= 0x20:
        s += chr((0x20 | (v & 0x1f)) + 63)
        v >>= 5
    return s + chr(v + 63)


def encode(pts):
    out, pl, pn = '', 0, 0
    for la, lo in pts:
        a, b = round(la * 1e5), round(lo * 1e5)
        out += enc_num(a - pl) + enc_num(b - pn)
        pl, pn = a, b
    return out


def simplify(pts, eps):
    if len(pts) < 3:
        return pts
    (ax, ay), (bx, by) = pts[0], pts[-1]
    dmax, idx = 0.0, 0
    for i in range(1, len(pts) - 1):
        px, py = pts[i]
        dx, dy = bx - ax, by - ay
        if dx or dy:
            d = abs(dy * px - dx * py + bx * ay - by * ax) / (math.hypot(dx, dy) or 1e-12)
        else:
            d = math.hypot(px - ax, py - ay)
        if d > dmax:
            dmax, idx = d, i
    if dmax > eps:
        return simplify(pts[:idx + 1], eps)[:-1] + simplify(pts[idx:], eps)
    return [pts[0], pts[-1]]


def point_in_ring(pt, ring):
    x, y = pt[1], pt[0]
    inside = False
    n = len(ring)
    for i in range(n):
        y1, x1 = ring[i]
        y2, x2 = ring[i - 1]
        if (y1 > y) != (y2 > y) and x < (x2 - x1) * (y - y1) / (y2 - y1) + x1:
            inside = not inside
    return inside


def inside(pt, rings):
    return any(point_in_ring(pt, ring) for ring in rings)


def inside_with_holes(pt, outer_rings, inner_rings):
    return inside(pt, outer_rings) and not inside(pt, inner_rings)


def in_box(pt, box):
    return box[0] <= pt[0] <= box[2] and box[1] <= pt[1] <= box[3]


def expand_box(box, meters):
    mid_lat = (box[0] + box[2]) / 2.0
    d_lat = meters / 111320.0
    d_lon = meters / (111320.0 * math.cos(math.radians(mid_lat)))
    return (box[0] - d_lat, box[1] - d_lon, box[2] + d_lat, box[3] + d_lon)


def union_boxes(boxes):
    return (
        min(b[0] for b in boxes),
        min(b[1] for b in boxes),
        max(b[2] for b in boxes),
        max(b[3] for b in boxes),
    )


def dist_m(a, b):
    return math.hypot((a[0] - b[0]) * 111320, (a[1] - b[1]) * 111320 * math.cos(math.radians(a[0])))


def polyline_len_m(pts):
    return sum(dist_m(pts[i], pts[i + 1]) for i in range(len(pts) - 1))


def span_m(pts):
    if not pts:
        return (0.0, 0.0)
    la0 = min(p[0] for p in pts)
    la1 = max(p[0] for p in pts)
    lo0 = min(p[1] for p in pts)
    lo1 = max(p[1] for p in pts)
    k = math.cos(math.radians((la0 + la1) / 2.0))
    return ((lo1 - lo0) * 111320.0 * k, (la1 - la0) * 111320.0)


def bbox_area_m2(pts):
    w, h = span_m(pts)
    return w * h


def clip_segment(p0, p1, box):
    """Liang-Barsky segment clip against (min_lat, min_lon, max_lat, max_lon)."""
    y0, x0 = p0
    y1, x1 = p1
    ymin, xmin, ymax, xmax = box
    dx = x1 - x0
    dy = y1 - y0
    t0, t1 = 0.0, 1.0
    for p, q in ((-dx, x0 - xmin), (dx, xmax - x0), (-dy, y0 - ymin), (dy, ymax - y0)):
        if p == 0:
            if q < 0:
                return None
        else:
            r = q / p
            if p < 0:
                if r > t1:
                    return None
                if r > t0:
                    t0 = r
            else:
                if r < t0:
                    return None
                if r < t1:
                    t1 = r
    c0 = (y0 + t0 * dy, x0 + t0 * dx)
    c1 = (y0 + t1 * dy, x0 + t1 * dx)
    return c0, c1, (t0 > 0.0), (t1 < 1.0)


def clip_polyline(pts, box):
    """Clip open polyline to box, splitting into contiguous visible chunks."""
    chunks = []
    cur = []
    for i in range(len(pts) - 1):
        res = clip_segment(pts[i], pts[i + 1], box)
        if res is None:
            if len(cur) >= 2:
                chunks.append(cur)
            cur = []
            continue
        c0, c1, clipped_start, clipped_end = res
        if not cur or clipped_start:
            if len(cur) >= 2:
                chunks.append(cur)
            cur = [c0, c1]
        else:
            if cur[-1] != c1:
                cur.append(c1)
        if clipped_end:
            chunks.append(cur)
            cur = []
    if len(cur) >= 2:
        chunks.append(cur)
    return chunks


def clip_polygon(ring, box):
    """Sutherland-Hodgman polygon clip against (min_lat, min_lon, max_lat, max_lon)."""
    ymin, xmin, ymax, xmax = box
    pts = ring[:-1] if len(ring) >= 2 and ring[0] == ring[-1] else ring[:]
    if len(pts) < 3:
        return []

    def clip_edge(poly, inside_fn, intersect_fn):
        if not poly:
            return []
        out = []
        prev = poly[-1]
        prev_in = inside_fn(prev)
        for curr in poly:
            curr_in = inside_fn(curr)
            if curr_in:
                if not prev_in:
                    out.append(intersect_fn(prev, curr))
                out.append(curr)
            elif prev_in:
                out.append(intersect_fn(prev, curr))
            prev, prev_in = curr, curr_in
        return out

    def ix_x(a, b, x):
        dx = b[1] - a[1]
        t = (x - a[1]) / dx if abs(dx) > 1e-12 else 0.0
        return (a[0] + t * (b[0] - a[0]), x)

    def ix_y(a, b, y):
        dy = b[0] - a[0]
        t = (y - a[0]) / dy if abs(dy) > 1e-12 else 0.0
        return (y, a[1] + t * (b[1] - a[1]))

    pts = clip_edge(pts, lambda p: p[1] >= xmin, lambda a, b: ix_x(a, b, xmin))
    pts = clip_edge(pts, lambda p: p[1] <= xmax, lambda a, b: ix_x(a, b, xmax))
    pts = clip_edge(pts, lambda p: p[0] >= ymin, lambda a, b: ix_y(a, b, ymin))
    pts = clip_edge(pts, lambda p: p[0] <= ymax, lambda a, b: ix_y(a, b, ymax))
    if len(pts) < 3:
        return []
    if pts[0] != pts[-1]:
        pts.append(pts[0])
    return pts


def scanline_interior_point(outer_rings, inner_rings):
    """计算严格落在多边形外环内且避开内洞的代表点（优先居中且最宽水平线段中点）。"""
    all_pts = [p for r in outer_rings for p in r]
    if not all_pts:
        return (0.0, 0.0)
    min_lat = min(p[0] for p in all_pts)
    max_lat = max(p[0] for p in all_pts)
    min_lon = min(p[1] for p in all_pts)
    max_lon = max(p[1] for p in all_pts)
    mid_lat = (min_lat + max_lat) / 2.0
    mid_lon = (min_lon + max_lon) / 2.0

    cx = sum(p[0] for p in all_pts) / len(all_pts)
    cy = sum(p[1] for p in all_pts) / len(all_pts)
    cand5 = (round(cx, 5), round(cy, 5))
    if inside_with_holes(cand5, outer_rings, inner_rings):
        return cand5

    lats = sorted({p[0] for p in all_pts})
    probe_lats = []
    for i in range(len(lats) - 1):
        if lats[i + 1] - lats[i] > 1e-7:
            probe_lats.append((lats[i] + lats[i + 1]) / 2.0)
    for k in range(1, 20):
        probe_lats.append(min_lat + (max_lat - min_lat) * k / 20.0)

    def crossings_at(y, ring):
        xs = []
        n = len(ring)
        for i in range(n):
            y1, x1 = ring[i]
            y2, x2 = ring[i - 1]
            if (y1 > y) != (y2 > y):
                xs.append(x1 + (y - y1) * (x2 - x1) / (y2 - y1))
        xs.sort()
        return xs

    best_score = -1.0
    best_pt = (cx, cy)
    span_lat = max(max_lat - min_lat, 1e-6)
    span_lon = max(max_lon - min_lon, 1e-6)

    for y in probe_lats:
        xs = []
        for ring in outer_rings + inner_rings:
            xs.extend(crossings_at(y, ring))
        xs.sort()
        for i in range(len(xs) - 1):
            x0, x1 = xs[i], xs[i + 1]
            width = x1 - x0
            if width <= 1e-7:
                continue
            mx = (x0 + x1) / 2.0
            if not inside_with_holes((y, mx), outer_rings, inner_rings):
                continue
            lat_pen = abs(y - mid_lat) / span_lat
            lon_pen = abs(mx - mid_lon) / span_lon
            score = width * (1.0 - 0.15 * (lat_pen + lon_pen))
            if score > best_score:
                best_score = score
                best_pt = (y, mx)

    r5 = (round(best_pt[0], 5), round(best_pt[1], 5))
    if inside_with_holes(r5, outer_rings, inner_rings):
        return r5
    r6 = (round(best_pt[0], 6), round(best_pt[1], 6))
    if inside_with_holes(r6, outer_rings, inner_rings):
        return r6
    return r5


def near_ring(pt, rings, m):
    return any(dist_m(pt, p) < m for ring in rings for p in ring)


def kind_of(name, tags):
    a = tags.get('amenity', '')
    b = tags.get('building', '')
    l = tags.get('leisure', '')
    s = tags.get('shop', '')
    if a == 'library' or '图书' in name:
        return 'LIBRARY'
    if a in ('restaurant', 'fast_food', 'food_court', 'canteen') or re.search(r'(苑|食堂|餐厅|面屋)$', name):
        return 'CANTEEN'
    if a == 'cafe' or s:
        return 'SHOP'
    if b in ('dormitory', 'apartments', 'residential') or re.search(r'(舍|公寓|宿舍)', name):
        return 'DORM'
    if re.search(r'门(（.*）)?$', name) and not b:
        return 'GATE'
    if l in ('pitch', 'sports_centre', 'stadium', 'track') or re.search(r'(操场|体育|球场|田径)', name):
        return 'SPORT'
    if b in ('university', 'school', 'college', 'yes', 'hospital', 'civic', 'public') or re.search(
        r'(楼|馆|中心|学院|实验室|大厦|坊|部|巨构)', name
    ):
        return 'BUILDING'
    if l in ('park', 'garden') or tags.get('landuse') in ('meadow', 'grass') or tags.get('tourism'):
        return 'LANDMARK'
    return 'OTHER'


def is_park_tags(tags):
    return (
        tags.get('leisure') in PARK_LEISURE
        or tags.get('landuse') in PARK_LANDUSE
        or tags.get('natural') in PARK_NATURAL
    )


def is_water_tags(tags):
    return (
        tags.get('natural') == 'water'
        or tags.get('landuse') in WATER_LANDUSE
        or tags.get('waterway') in WATER_WATERWAY
    )


def normalize_subway_name(name):
    s = name.strip()
    s = re.sub(r'[-－\s]*[A-Za-z]\d*口$', '', s)
    s = re.sub(r'（[^）]*口）$', '', s)
    s = re.sub(r'站$', '', s)
    return s.strip()


SKIP = re.compile(
    r'(社区|家属院|宾馆|酒店|影城|MOMOPARK|阳阳|皇家|郝佳|罗家寨|附中|附小|附属中学|附属小学|幼儿园|派出所|消防|银行|一村|二村|三村|新家园|大钧院)'
)


def load(fname):
    r = ET.parse(fname).getroot()
    nodes = {n.get('id'): (float(n.get('lat')), float(n.get('lon'))) for n in r.iter('node')}
    ways = {w.get('id'): w for w in r.iter('way')}
    rels = {x.get('id'): x for x in r.iter('relation')}
    return r, nodes, ways, rels


def way_pts(w, nodes):
    return [nodes[nd.get('ref')] for nd in w.findall('nd') if nd.get('ref') in nodes]


def assemble(segs):
    rings = []
    segs = [s[:] for s in segs if s]
    while segs:
        cur = segs.pop(0)
        changed = True
        while changed and cur[0] != cur[-1]:
            changed = False
            for i, s in enumerate(segs):
                if s[0] == cur[-1]:
                    cur += s[1:]
                    segs.pop(i)
                    changed = True
                    break
                if s[-1] == cur[-1]:
                    cur += s[::-1][1:]
                    segs.pop(i)
                    changed = True
                    break
        rings.append(cur)
    return rings


def shorten_name(name):
    short = re.sub(
        r'^(西安交通大学|交大)(\(.*?\)|（.*?）)?(雁塔校区|曲江校区|创新港校区|兴庆校区)?(医学校区)?[-－\s]?',
        '',
        name,
    )
    return {'医院': '校医院', '': name}.get(short, short)


def main():
    out_path = sys.argv[1]
    osm_dir = sys.argv[2] if len(sys.argv) > 2 else 'osm'

    out = []
    for fname, title, fn_prefix, (btype, bid) in CAMPUS:
        fpath = os.path.join(osm_dir, f'{fname}.osm')
        if not os.path.exists(fpath):
            raise FileNotFoundError(f'Missing OSM file: {fpath}')
        r, nodes, ways, rels = load(fpath)
        if btype == 'box':
            la0, lo0, la1, lo1 = bid
            rings = [[(la0, lo0), (la0, lo1), (la1, lo1), (la1, lo0), (la0, lo0)]]
            bid_str = ''
        elif btype == 'way':
            rings = [way_pts(ways[bid], nodes)]
            bid_str = bid
        else:
            rel = rels[bid]
            segs = [
                way_pts(ways[m.get('ref')], nodes)
                for m in rel.findall('member')
                if m.get('type') == 'way' and m.get('role') in ('outer', '') and m.get('ref') in ways
            ]
            rings = assemble(segs)
            bid_str = bid

        extra_boxes = EXTRA_ZONES.get(fname, [])

        def in_campus_or_extra(pt):
            return inside(pt, rings) or any(in_box(pt, b) for b in extra_boxes)

        # 核心边界 box 严格只由校区本体 rings 决定，保证 zoom = 1f 构图紧凑居中
        allpts = [p for ring in rings for p in ring]
        box = (
            min(p[0] for p in allpts),
            min(p[1] for p in allpts),
            max(p[0] for p in allpts),
            max(p[1] for p in allpts),
        )
        ref_box = union_boxes([box] + extra_boxes) if extra_boxes else box
        outer_box = expand_box(ref_box, OUTER_BUFFER_M)
        outer_label_box = expand_box(ref_box, OUTER_LABEL_BUFFER_M)
        subway_box = expand_box(ref_box, SUBWAY_BUFFER_M)
        outer_bldg_box = expand_box(ref_box, OUTER_BLDG_BUFFER_M)

        pois = []
        roads = []
        main_roads = []
        outer_main_roads = []
        outer_minor_candidates = []  # (length_m, enc)
        outer_park_candidates = []  # (area_m2, enc)
        outer_water_candidates = []  # (area_m2, enc)
        outer_bldg_candidates = []  # (area_m2, enc)
        unnamed_buildings = []
        road_name_anchors = []
        seen_road_names = set()
        outer_road_name_candidates = []  # (priority, name, pt)
        subway_candidates = []  # (priority, norm_name, display_name, pt)
        seen_el_ids = set()

        for el in list(r.iter('relation')) + list(r.iter('way')) + list(r.iter('node')):
            el_key = (el.tag, el.get('id'))
            if el_key in seen_el_ids:
                continue
            seen_el_ids.add(el_key)
            tags = {x.get('k'): x.get('v') for x in el.findall('tag')}

            inner_rings = []
            outer_rings = []
            if el.tag == 'relation':
                is_mp = tags.get('type') == 'multipolygon'
                if not is_mp:
                    continue
                is_campus_rel = any(k in tags for k in ('building', 'amenity', 'leisure'))
                is_park = is_park_tags(tags)
                is_water = is_water_tags(tags)
                if not (is_campus_rel or is_park or is_water):
                    continue
                outer_segs = [
                    way_pts(ways[m.get('ref')], nodes)
                    for m in el.findall('member')
                    if m.get('type') == 'way' and m.get('role') in ('outer', '') and m.get('ref') in ways
                ]
                inner_segs = [
                    way_pts(ways[m.get('ref')], nodes)
                    for m in el.findall('member')
                    if m.get('type') == 'way' and m.get('role') == 'inner' and m.get('ref') in ways
                ]
                outer_rings = assemble(outer_segs)
                inner_rings = assemble(inner_segs)
                if not outer_rings:
                    continue

                if el.get('id') != bid_str and (is_park or is_water):
                    for oring in outer_rings:
                        if len(oring) < 4 or oring[0] != oring[-1]:
                            continue
                        oc = scanline_interior_point([oring], [])
                        if in_campus_or_extra(oc):
                            continue
                        clipped = clip_polygon(oring, outer_box)
                        if len(clipped) < 4:
                            continue
                        w_m, h_m = span_m(clipped)
                        min_span = 20.0 if is_water else 32.0
                        if max(w_m, h_m) < min_span:
                            continue
                        simp = simplify(clipped, 0.00006)
                        if len(simp) >= 4:
                            area = w_m * h_m
                            if is_water:
                                outer_water_candidates.append((area, encode(simp)))
                            else:
                                outer_park_candidates.append((area, encode(simp)))

                if not is_campus_rel:
                    continue
                pts = max(outer_rings, key=len)
                c = scanline_interior_point(outer_rings, inner_rings)
            elif el.tag == 'way':
                pts = way_pts(el, nodes)
                if not pts:
                    continue
                hw = tags.get('highway')
                if hw:
                    inside_count = sum(inside(p, rings) for p in pts)
                    if hw in ROAD and inside_count * 2 >= len(pts):
                        enc = encode(simplify(pts, 0.00003))
                        roads.append(enc)
                        rname = tags.get('name:zh') or tags.get('name') or ''
                        if hw in MAIN_ROAD or re.search(r'(路|道|街)$', rname):
                            main_roads.append(enc)
                        if rname and rname not in seen_road_names and len(pts) >= 2:
                            mid = pts[len(pts) // 2]
                            if inside(mid, rings):
                                seen_road_names.add(rname)
                                road_name_anchors.append((rname, mid))
                    elif inside_count * 2 < len(pts):
                        is_outer_main = hw in OUTER_MAIN_ROAD
                        is_outer_minor = hw in OUTER_MINOR_KEEP
                        if is_outer_main or is_outer_minor:
                            chunks = clip_polyline(pts, outer_box)
                            rname = tags.get('name:zh') or tags.get('name') or ''
                            for ch in chunks:
                                clen = polyline_len_m(ch)
                                if is_outer_main:
                                    if clen < 12.0:
                                        continue
                                    simp = simplify(ch, 0.00005)
                                    if len(simp) >= 2:
                                        outer_main_roads.append(encode(simp))
                                        if rname and len(ch) >= 2:
                                            mid = ch[len(ch) // 2]
                                            if in_box(mid, outer_label_box) and not inside(mid, rings):
                                                prio = 0 if hw in ('trunk', 'primary', 'secondary') else 1
                                                outer_road_name_candidates.append((prio, rname, mid))
                                else:
                                    if clen < 25.0:
                                        continue
                                    simp = simplify(ch, 0.00006)
                                    if len(simp) >= 2:
                                        outer_minor_candidates.append((clen, encode(simp)))
                                        if rname and len(ch) >= 2:
                                            mid = ch[len(ch) // 2]
                                            if in_box(mid, outer_label_box) and not inside(mid, rings):
                                                outer_road_name_candidates.append((2, rname, mid))
                    continue

                is_closed = len(pts) >= 4 and pts[0] == pts[-1]
                if is_closed:
                    outer_rings = [pts]
                    c = scanline_interior_point(outer_rings, [])
                else:
                    c = (sum(p[0] for p in pts) / len(pts), sum(p[1] for p in pts) / len(pts))

                # 校外公园/绿地/水体
                if is_closed and el.get('id') != bid_str and not in_campus_or_extra(c):
                    is_park = is_park_tags(tags)
                    is_water = is_water_tags(tags)
                    if is_park or is_water:
                        clipped = clip_polygon(pts, outer_box)
                        if len(clipped) >= 4:
                            w_m, h_m = span_m(clipped)
                            min_span = 20.0 if is_water else 32.0
                            if max(w_m, h_m) >= min_span:
                                simp = simplify(clipped, 0.00006)
                                if len(simp) >= 4:
                                    area = w_m * h_m
                                    if is_water:
                                        outer_water_candidates.append((area, encode(simp)))
                                    else:
                                        outer_park_candidates.append((area, encode(simp)))

                # 校外约 400m 较大建筑轮廓（不含校内及附属区）
                bldg_val = tags.get('building')
                if is_closed and bldg_val and bldg_val != 'no' and el.get('id') != bid_str:
                    if not in_campus_or_extra(c) and in_box(c, outer_bldg_box):
                        w_m, h_m = span_m(pts)
                        if max(w_m, h_m) >= OUTER_BLDG_MIN_SPAN_M:
                            simp = simplify(pts, 0.00003)
                            if len(simp) >= 4:
                                outer_bldg_candidates.append((w_m * h_m, encode(simp)))
            else:
                pts = None
                c = nodes[el.get('id')]
                # 采集周边地铁站 / 地铁出入口
                if in_box(c, subway_box):
                    rw = tags.get('railway', '')
                    st = tags.get('station', '')
                    sw = tags.get('subway', '')
                    sname = tags.get('name:zh') or tags.get('name') or ''
                    if sname and '?' not in sname:
                        if rw == 'station' and (st == 'subway' or sw == 'yes'):
                            subway_candidates.append((0, normalize_subway_name(sname), normalize_subway_name(sname), c))
                        elif rw == 'stop' and (st == 'subway' or sw == 'yes'):
                            subway_candidates.append((1, normalize_subway_name(sname), normalize_subway_name(sname), c))
                        elif rw == 'subway_entrance':
                            subway_candidates.append((2, normalize_subway_name(sname), normalize_subway_name(sname), c))

            name = tags.get('name:zh') or tags.get('name') or tags.get('official_name')
            if not name and tags.get('building'):
                name = tags.get('building:ref') or tags.get('ref')

            if not name:
                # 保留校内及附属教学区暂未命名的建筑轮廓用于底图绘制，不混入 searchable places
                if tags.get('building') and pts and len(pts) >= 4 and in_campus_or_extra(c):
                    if el.get('id') != bid_str:
                        unnamed_buildings.append(encode(simplify(pts, 0.000015)))
                continue

            if 'highway' in tags or 'public_transport' in tags or SKIP.search(name):
                continue
            if el.get('id') == bid_str:
                continue

            kind = kind_of(name, tags)
            ok = in_campus_or_extra(c) or (kind == 'GATE' and near_ring(c, rings, 45))
            if not ok:
                continue
            if not inside(c, rings) and kind in ('OTHER', 'SHOP') and el.tag == 'node':
                continue
            if kind == 'OTHER' and el.tag == 'node':
                continue

            short = shorten_name(name)
            outline = encode(simplify(pts, 0.00001)) if pts and len(pts) >= 4 and kind not in ('GATE',) else ''

            if outer_rings:
                c = scanline_interior_point(outer_rings, inner_rings)

            dup = next(
                (
                    i for i, p in enumerate(pois)
                    if p[1] == kind and dist_m(p[2], c) < 35 and (p[0] in short or short in p[0])
                ),
                None,
            )
            if dup is not None:
                prev_name, prev_kind, prev_c, prev_outline = pois[dup]
                if len(short) < len(prev_name):
                    pois[dup] = (short, kind, c if outline else prev_c, outline or prev_outline)
                elif not prev_outline and outline:
                    pois[dup] = (prev_name, prev_kind, c, outline)
                continue

            pois.append((short, kind, c, outline))

        # 去重与限量筛选周边矢量层
        outer_main_roads = list(dict.fromkeys(outer_main_roads))

        outer_minor_candidates.sort(key=lambda x: x[0], reverse=True)
        seen_minor = set()
        outer_paths = []
        for _, enc in outer_minor_candidates:
            if enc not in seen_minor:
                seen_minor.add(enc)
                outer_paths.append(enc)
                if len(outer_paths) >= MAX_OUTER_MINOR:
                    break

        outer_park_candidates.sort(key=lambda x: x[0], reverse=True)
        seen_parks = set()
        outer_parks = []
        for _, enc in outer_park_candidates:
            if enc not in seen_parks:
                seen_parks.add(enc)
                outer_parks.append(enc)
                if len(outer_parks) >= MAX_OUTER_PARKS:
                    break

        outer_water_candidates.sort(key=lambda x: x[0], reverse=True)
        seen_water = set()
        outer_water = []
        for _, enc in outer_water_candidates:
            if enc not in seen_water:
                seen_water.add(enc)
                outer_water.append(enc)
                if len(outer_water) >= MAX_OUTER_WATER:
                    break

        outer_bldg_candidates.sort(key=lambda x: x[0], reverse=True)
        seen_bldgs = set()
        outer_buildings = []
        for _, enc in outer_bldg_candidates:
            if enc not in seen_bldgs:
                seen_bldgs.add(enc)
                outer_buildings.append(enc)
                if len(outer_buildings) >= MAX_OUTER_BUILDINGS:
                    break

        # 周边道路名：优先主干道，排除校内已标注名，空间去重
        outer_road_name_candidates.sort(key=lambda x: x[0])
        outer_road_names = []
        for prio, rname, pt in outer_road_name_candidates:
            if prio == 2 and len(outer_road_names) >= 12:
                continue
            if rname in seen_road_names:
                continue
            if any(prev_n == rname and dist_m(prev_p, pt) < 380 for prev_n, prev_p in outer_road_names):
                continue
            if any(dist_m(prev_p, pt) < 120 for _, prev_p in outer_road_names):
                continue
            outer_road_names.append((rname, pt))
            if len(outer_road_names) >= MAX_OUTER_ROAD_NAMES:
                break

        # 地铁站去重：station > stop > entrance，同名 400m 内只保留最高优先级
        subway_candidates.sort(key=lambda x: x[0])
        subway_stops = []
        for prio, norm, disp, pt in subway_candidates:
            if not norm:
                continue
            if any(prev_norm == norm and dist_m(prev_p, pt) < 400 for prev_norm, _, prev_p in subway_stops):
                continue
            subway_stops.append((norm, disp, pt))

        boundary = [encode(simplify(ring, 0.00002)) for ring in rings]
        out.append((
            fn_prefix, title, box, boundary, pois, roads, main_roads,
            outer_paths, outer_main_roads, outer_parks, outer_water, outer_buildings,
            unnamed_buildings, road_name_anchors, outer_road_names, subway_stops,
        ))
        print(
            f'{title}: {len(pois)} pois, {len(roads)} roads ({len(main_roads)} main), '
            f'outerMain={len(outer_main_roads)}, outerMinor={len(outer_paths)}, '
            f'parks={len(outer_parks)}, water={len(outer_water)}, outerBldg={len(outer_buildings)}, '
            f'unnamed={len(unnamed_buildings)}, roadNames={len(road_name_anchors)}, '
            f'outerRoadNames={len(outer_road_names)}, subway={len(subway_stops)}',
            file=sys.stderr,
        )

    def kstr(s):
        return '"' + s.replace('\\', '\\\\').replace('"', '\\"').replace('$', '\\$') + '"'

    def emit_string_list(lines, fn_name, items):
        lines.append(f'private fun {fn_name}(): List<String> = listOf(')
        for i in range(0, len(items), 4):
            lines.append('    ' + ' '.join(kstr(x) + ',' for x in items[i:i + 4]))
        lines.append(')')
        lines.append('')

    lines = [
        'package com.xjtu.toolbox.campusmap',
        '',
        '// 由 OpenStreetMap 数据生成（© OpenStreetMap contributors，ODbL 1.0），不要手改；课表楼名与分区别名见 CampusMap.kt。',
        '',
        'internal val GENERATED_CAMPUS_MAPS: List<CampusMapData> = listOf(',
    ]
    for item in out:
        fn_prefix = item[0]
        lines.append(f'    {fn_prefix}CampusMap(),')
    lines.append(')')
    lines.append('')

    for (
        fn_prefix, title, box, boundary, pois, roads, main_roads,
        outer_paths, outer_main_roads, outer_parks, outer_water, outer_buildings,
        unnamed_buildings, road_names, outer_road_names, subway_stops,
    ) in out:
        helper_refs = {}
        for field_key, items in [
            ('paths', roads),
            ('mainPaths', main_roads),
            ('outerPaths', outer_paths),
            ('outerMainPaths', outer_main_roads),
            ('outerParks', outer_parks),
            ('outerWater', outer_water),
            ('outerBuildings', outer_buildings),
            ('unnamedBuildings', unnamed_buildings),
        ]:
            if len(items) > 40:
                hname = f'{fn_prefix}{field_key[0].upper()}{field_key[1:]}'
                emit_string_list(lines, hname, items)
                helper_refs[field_key] = f'{hname}()'

        lines.append(f'private fun {fn_prefix}CampusMap(): CampusMapData = CampusMapData(')
        lines.append(f'    campus = {kstr(title)},')
        lines.append(f'    minLat = {box[0]:.5f}, minLon = {box[1]:.5f}, maxLat = {box[2]:.5f}, maxLon = {box[3]:.5f},')
        lines.append('    boundary = listOf(' + ', '.join(kstr(b) for b in boundary) + '),')
        lines.append('    places = listOf(')
        for name, kind, c, outline in pois:
            lines.append(f'        CampusPlace({kstr(name)}, PlaceKind.{kind}, {c[0]:.5f}, {c[1]:.5f}, {kstr(outline)}),')
        lines.append('    ),')

        def emit_field(field_key, items):
            if not items:
                return
            if field_key in helper_refs:
                lines.append(f'    {field_key} = {helper_refs[field_key]},')
            else:
                lines.append(f'    {field_key} = listOf(')
                for i in range(0, len(items), 4):
                    lines.append('        ' + ' '.join(kstr(x) + ',' for x in items[i:i + 4]))
                lines.append('    ),')

        emit_field('paths', roads)
        emit_field('mainPaths', main_roads)
        emit_field('outerPaths', outer_paths)
        emit_field('outerMainPaths', outer_main_roads)
        emit_field('outerParks', outer_parks)
        emit_field('outerWater', outer_water)
        emit_field('outerBuildings', outer_buildings)
        emit_field('unnamedBuildings', unnamed_buildings)

        if road_names:
            lines.append('    roadNames = listOf(')
            for rname, c in road_names:
                lines.append(f'        CampusPlace({kstr(rname)}, PlaceKind.OTHER, {c[0]:.5f}, {c[1]:.5f}),')
            lines.append('    ),')
        if outer_road_names:
            lines.append('    outerRoadNames = listOf(')
            for rname, c in outer_road_names:
                lines.append(f'        CampusPlace({kstr(rname)}, PlaceKind.OTHER, {c[0]:.5f}, {c[1]:.5f}),')
            lines.append('    ),')
        if subway_stops:
            lines.append('    subwayStops = listOf(')
            for _, disp, c in subway_stops:
                lines.append(f'        CampusPlace({kstr(disp)}, PlaceKind.OTHER, {c[0]:.5f}, {c[1]:.5f}),')
            lines.append('    ),')
        lines.append(')')
        lines.append('')

    io.open(out_path, 'w', encoding='utf-8', newline='\n').write('\n'.join(lines).rstrip() + '\n')


if __name__ == '__main__':
    main()
