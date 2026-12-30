"""
CHICA CON CUERNOS - personaje low poly (malla + esqueleto + pose)

COMO USARLO
  1. Abre Blender y ponte en Object Mode. No hace falta seleccionar nada.
  2. Pestana Scripting > New > pega este texto > Run Script (Alt+P).
  3. Mueve la linea de tiempo: frame 1 = A-pose, frame 20 = pose de la referencia.

QUE HACE
  Crea la coleccion "ChicaCuernos". Si la vuelves a ejecutar, borra y rehace SOLO
  esa coleccion; guarda con otro nombre si habias editado la malla a mano.

EJES: Z arriba, el personaje mira hacia -Y. ".L" es SU izquierda (+X).
Todo esta en metros.
"""
import bpy
import bmesh
from math import cos, sin, pi
from mathutils import Vector

COL = "ChicaCuernos"
V = Vector


# ------------------------------------------------------------------ utilidades
def limpiar():
    """Borra solo lo creado por una ejecucion anterior de este script."""
    if bpy.context.object and bpy.context.object.mode != 'OBJECT':
        bpy.ops.object.mode_set(mode='OBJECT')
    vieja = bpy.data.collections.get(COL)
    if vieja:
        for ob in list(vieja.objects):
            datos = ob.data
            bpy.data.objects.remove(ob, do_unlink=True)
            if datos and datos.users == 0:
                if isinstance(datos, bpy.types.Mesh):
                    bpy.data.meshes.remove(datos)
                elif isinstance(datos, bpy.types.Armature):
                    bpy.data.armatures.remove(datos)
        bpy.data.collections.remove(vieja)
    col = bpy.data.collections.new(COL)
    bpy.context.scene.collection.children.link(col)
    return col


class Pieza:
    """Acumula vertices, caras y pesos de una pieza antes de crear el objeto."""

    def __init__(self, nombre):
        self.nombre, self.v, self.f, self.w = nombre, [], [], []

    def loft(self, anillos):
        """Une anillos de puntos con quads. anillos = [(puntos, pesos), ...]
        Un anillo de 1 punto cierra en punta; los demas extremos llevan tapa."""
        ids = []
        for pts, pesos in anillos:
            ids.append(list(range(len(self.v), len(self.v) + len(pts))))
            self.v += [V(p) for p in pts]
            self.w += [pesos] * len(pts)
        for a, b in zip(ids, ids[1:]):
            n = max(len(a), len(b))
            for i in range(n):
                j = (i + 1) % n
                if len(a) == 1:
                    self.f.append((a[0], b[j], b[i]))
                elif len(b) == 1:
                    self.f.append((a[i], a[j], b[0]))
                else:
                    self.f.append((a[i], a[j], b[j], b[i]))
        for tapa in (ids[0], ids[-1]):
            if len(tapa) > 2:
                self.f.append(tuple(tapa))

    def tubo(self, puntos, radios, pesos, n=6, ref=(0, 1, 0), giro=0.0):
        """Loft a lo largo de un camino. radios = [(ancho, fondo) o 0, ...]"""
        P = [V(p) for p in puntos]
        ref, anillos = V(ref), []
        for i, p in enumerate(P):
            t = (P[min(i + 1, len(P) - 1)] - P[max(i - 1, 0)]).normalized()
            lado = ref.cross(t).normalized()
            fondo = t.cross(lado).normalized()
            if radios[i] == 0:
                anillos.append(([p], pesos[i]))
                continue
            rx, ry = radios[i]
            anillos.append(([p + lado * rx * cos(a) + fondo * ry * sin(a)
                             for a in (2 * pi * k / n + giro for k in range(n))],
                            pesos[i]))
        self.loft(anillos)

    def crear(self, col, rig, mat):
        me = bpy.data.meshes.new(self.nombre)
        me.from_pydata([tuple(p) for p in self.v], [], self.f)
        bm = bmesh.new()
        bm.from_mesh(me)
        bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
        bm.to_mesh(me)
        bm.free()
        me.materials.append(mat)
        ob = bpy.data.objects.new(self.nombre, me)
        col.objects.link(ob)
        for i, pesos in enumerate(self.w):
            for hueso, peso in pesos.items():
                g = ob.vertex_groups.get(hueso) or ob.vertex_groups.new(name=hueso)
                g.add([i], peso, 'REPLACE')
        ob.parent = rig
        ob.modifiers.new("Armature", 'ARMATURE').object = rig
        return ob


def anillo(cx, cy, z, rx, ry, n=8, giro=None):
    """Anillo horizontal con una cara plana mirando al frente."""
    giro = pi / n if giro is None else giro
    return [(cx + rx * sin(2 * pi * k / n + giro),
             cy - ry * cos(2 * pi * k / n + giro), z) for k in range(n)]


# ------------------------------------------------------------------- esqueleto
TRENZA = [(.09, .07, 1.57), (.13, .12, 1.50), (.15, .15, 1.41), (.16, .17, 1.32),
          (.17, .18, 1.23), (.17, .185, 1.14), (.17, .19, 1.03)]
COLA = [(0, .07, 1.09), (0, .17, 1.03), (0, .25, .94), (0, .31, .84),
        (0, .36, .74), (0, .39, .63), (0, .40, .50)]
HOMBRO, CODO, MUNECA = V((.095, .01, 1.385)), V((.235, .02, 1.225)), V((.37, 0, 1.07))
MANO = MUNECA + (MUNECA - CODO).normalized() * .115
CADERA, RODILLA, TOBILLO = V((.075, 0, 1.03)), V((.085, -.008, .65)), V((.120, .015, .09))


def crear_rig(col):
    arm = bpy.data.armatures.new("RIG_ChicaCuernos")
    rig = bpy.data.objects.new("RIG_ChicaCuernos", arm)
    col.objects.link(rig)
    bpy.context.view_layer.update()
    for o in bpy.context.selected_objects:
        o.select_set(False)
    bpy.context.view_layer.objects.active = rig
    rig.select_set(True)
    bpy.ops.object.mode_set(mode='EDIT')

    def hueso(nombre, a, b, padre=None, deforma=True):
        e = arm.edit_bones.new(nombre)
        e.head, e.tail, e.use_deform = V(a), V(b), deforma
        if padre:
            e.parent = arm.edit_bones[padre]
            e.use_connect = (e.head - e.parent.tail).length < 1e-5
        return nombre

    hueso("root", (0, 0, 0), (0, .2, 0), deforma=False)
    hueso("hips", (0, 0, 1.05), (0, 0, 1.17), "root")
    hueso("spine", (0, 0, 1.17), (0, 0, 1.28), "hips")
    hueso("chest", (0, 0, 1.28), (0, 0, 1.41), "spine")
    hueso("neck", (0, 0, 1.41), (0, 0, 1.475), "chest")
    hueso("head", (0, 0, 1.475), (0, 0, 1.71), "neck")
    for lado, s in ((".L", 1), (".R", -1)):
        m = lambda p: V((p.x * s, p.y, p.z))
        hueso("upper_arm" + lado, m(HOMBRO), m(CODO), "chest")
        hueso("forearm" + lado, m(CODO), m(MUNECA), "upper_arm" + lado)
        hueso("hand" + lado, m(MUNECA), m(MANO), "forearm" + lado)
        hueso("thigh" + lado, m(CADERA), m(RODILLA), "hips")
        hueso("shin" + lado, m(RODILLA), m(TOBILLO), "thigh" + lado)
        hueso("foot" + lado, m(TOBILLO), m(V((.123, -.13, .03))), "shin" + lado)
    for base, camino, padre in (("braid", TRENZA, "head"), ("tail", COLA, "hips")):
        for i, (a, b) in enumerate(zip(camino, camino[1:]), 1):
            padre = hueso(f"{base}_{i:02d}", a, b, padre)
    bpy.ops.object.mode_set(mode='OBJECT')
    rig.show_in_front = True
    return rig


# ----------------------------------------------------------------------- malla
def cabeza():
    p = Pieza("Cabeza")
    h = {"head": 1}
    # Contorno de la cara (mitad derecha de la imagen); el centro es la nariz.
    c = [(0, 1.470), (.030, 1.482), (.066, 1.525), (.078, 1.580), (.070, 1.640), (.035, 1.675)]
    cont = c + [(0, 1.680)] + [(-x, z) for x, z in reversed(c[1:])]

    def corte(y, k, dz=0.0):
        return [(x * k, y, 1.58 + (z - 1.58) * k + dz) for x, z in cont]
    p.loft([([(0, -.108, 1.555)], h), (corte(-.090, .88), h), (corte(-.050, 1.0), h),
            (corte(.030, 1.02, .01), h), (corte(.085, .75, .02), h)])
    p.loft([(anillo(0, .005, 1.375, .042, .036, 6), {"chest": 1}),
            (anillo(0, .000, 1.430, .031, .030, 6), {"neck": 1}),
            (anillo(0, .000, 1.500, .031, .030, 6), {"head": 1})])
    return p


def pelo():
    p = Pieza("Pelo")
    h = {"head": 1}
    # Casco: arcos de delante hacia atras.
    arco = [(-.090, 1.50), (-.100, 1.57), (-.088, 1.645), (-.045, 1.695), (0, 1.708),
            (.045, 1.695), (.088, 1.645), (.100, 1.57), (.090, 1.50)]

    def casco(y, k, dz):
        return ([(x * k, y, 1.58 + (z - 1.58) * k + dz) for x, z in arco], h)
    p.loft([casco(-.045, .97, 0), casco(.010, 1.03, 0), casco(.075, 1.0, -.005),
            casco(.120, .72, -.01)])

    def mechon(pts, anchos, grosor=.012):
        r = [(a, grosor) if a else 0 for a in anchos]
        p.tubo(pts, r, [h] * len(pts), n=4, ref=(0, 1, .25))
    mechon([(0, -.030, 1.700), (0, -.085, 1.675), (.002, -.116, 1.625), (.006, -.122, 1.560)],
           [.030, .036, .030, 0])
    for s in (1, -1):
        mechon([(s * .035, -.030, 1.696), (s * .046, -.083, 1.668), (s * .046, -.110, 1.625),
                (s * .036, -.112, 1.580)], [.030, .036, .028, 0])
        mechon([(s * .066, -.025, 1.675), (s * .084, -.066, 1.635), (s * .088, -.080, 1.560),
                (s * .080, -.082, 1.500), (s * .066, -.084, 1.440)], [.026, .034, .030, .022, 0],
               .016)
        mechon([(s * .085, .000, 1.660), (s * .108, -.020, 1.610), (s * .122, -.026, 1.550)],
               [.024, .024, 0], .018)
    return p


def cuernos():
    p = Pieza("Cuernos")
    for s in (1, -1):
        p.tubo([(s * x, y, z) for x, y, z in
                [(.050, .015, 1.655), (.090, .012, 1.672), (.128, .008, 1.700),
                 (.146, .002, 1.740), (.134, -.006, 1.778), (.100, -.014, 1.803)]],
               [(.030, .030), (.036, .036), (.036, .036), (.031, .031), (.021, .021), (.006, .006)],
               [{"head": 1}] * 6, n=6)
    return p


def orejas():
    p = Pieza("Orejas")
    for s in (1, -1):
        p.tubo([(s * .080, .015, 1.610), (s * .120, .012, 1.615), (s * .160, .008, 1.600),
                (s * .190, .004, 1.575)],
               [(.014, .010), (.026, .012), (.022, .010), 0], [{"head": 1}] * 4, n=4)
    return p


def trenza():
    p = Pieza("Trenza")
    pts, rad, pes = [], [], []
    for i, (a, b) in enumerate(zip(TRENZA[:5], TRENZA[1:6]), 1):
        a, b, w = V(a), V(b), {f"braid_{i:02d}": 1}
        k = 1 - .07 * i
        union = {f"braid_{i-1:02d}": .5, f"braid_{i:02d}": .5} if i > 1 else {"head": 1}
        pts += [a, a.lerp(b, .35), a.lerp(b, .75)]          # nudo + dos anillos anchos
        rad += [(.032 * k, .029 * k), (.060 * k, .050 * k), (.052 * k, .044 * k)]
        pes += [union, w, w]
    a, b, w = V(TRENZA[5]), V(TRENZA[6]), {"braid_06": 1}
    pts += [a, a.lerp(b, .25), a.lerp(b, .7), b + (b - a) * .15]  # mechon final
    rad += [(.022, .021), (.056, .046), (.064, .050), (.034, .028)]
    pes += [{"braid_05": .5, "braid_06": .5}, w, w, w]
    p.tubo(pts, rad, pes, n=6)
    return p


def cola():
    p = Pieza("Cola")
    pes = [{"hips": 1}] + [{f"tail_{i:02d}": .5, f"tail_{i+1:02d}": .5} for i in range(1, 6)]
    fin = {"tail_06": 1}
    a, b = V(COLA[5]), V(COLA[6])
    p.tubo(COLA[:6] + [a.lerp(b, .3), a.lerp(b, .7), b + (b - a) * .25],
           [(.026, .026), (.026, .026), (.025, .025), (.024, .024), (.023, .023), (.022, .022),
            (.044, .036), (.036, .030), 0], pes + [fin] * 3, n=6, ref=(1, 0, 0))
    return p


def torso():
    p = Pieza("Torso")
    p.loft([(anillo(0, .005, 1.060, .112, .078), {"hips": 1}),
            (anillo(0, .003, 1.130, .098, .070), {"hips": 1}),
            (anillo(0, .000, 1.190, .078, .058), {"hips": .5, "spine": .5}),
            (anillo(0, .000, 1.245, .080, .058), {"spine": 1}),
            (anillo(0, .000, 1.300, .098, .066), {"spine": .4, "chest": .6}),
            (anillo(0, .004, 1.365, .112, .064), {"chest": 1}),
            (anillo(0, .008, 1.405, .082, .046), {"chest": 1}),
            (anillo(0, .008, 1.420, .040, .034), {"chest": 1})])
    # Volumen del pecho: bloque biselado del jersey, como en la referencia.
    def rect(y, a, z0, z1, b):
        return ([(-a, y, z0 + b), (-a + b, y, z0), (a - b, y, z0), (a, y, z0 + b),
                 (a, y, z1 - b), (a - b, y, z1), (-a + b, y, z1), (-a, y, z1 - b)], {"chest": 1})
    p.loft([rect(-.030, .092, 1.285, 1.385, .012), rect(-.085, .088, 1.288, 1.375, .014),
            rect(-.104, .072, 1.303, 1.360, .010)])
    return p


def lazo():
    p = Pieza("Lazo")
    c = {"chest": 1}
    p.loft([(anillo(0, .004, 1.392, .066, .054), c), (anillo(0, .002, 1.418, .050, .046), c),
            (anillo(0, .002, 1.432, .043, .040), c)])
    p.tubo([(0, -.050, 1.412), (0, -.072, 1.408), (0, -.080, 1.406)],
           [(.012, .012), (.013, .013), (.008, .008)], [c] * 3, n=4, ref=(0, 0, 1), giro=pi / 4)
    for s in (1, -1):
        p.tubo([(s * .006, -.068, 1.408), (s * .038, -.078, 1.418), (s * .060, -.076, 1.414)],
               [(.007, .006), (.020, .008), (.016, .006)], [c] * 3, n=4, giro=pi / 4)
        p.tubo([(s * .004, -.070, 1.402), (s * .016, -.106, 1.372), (s * .026, -.116, 1.335)],
               [(.007, .004), (.011, .004), (.013, .004)], [c] * 3, n=4, giro=pi / 4)
    return p


def falda():
    p = Pieza("Falda")
    h = {"hips": 1}
    p.loft([(anillo(0, .002, 1.188, .084, .064), h), (anillo(0, .003, 1.180, .090, .069), h),
            (anillo(0, .004, 1.125, .134, .108), h), (anillo(0, .004, 1.115, .126, .100), h)])
    n = 24

    def tablas(z, rx, ry, prof):
        """Anillo en zigzag: los vertices alternos se hunden y forman las tablas."""
        return [(rx * (1 - prof * (k % 2)) * sin(2 * pi * k / n),
                 .004 - ry * (1 - prof * (k % 2)) * cos(2 * pi * k / n), z) for k in range(n)]
    # Baja por fuera y vuelve por dentro: malla cerrada con grosor.
    p.loft([(tablas(1.135, .118, .092, 0), h), (tablas(1.122, .134, .108, .02), h),
            (tablas(.985, .222, .192, .10), h), (tablas(.985, .214, .184, .10), h),
            (tablas(1.112, .124, .098, .02), h)])
    return p


def espejo(p, construir):
    for lado, s in ((".L", 1), (".R", -1)):
        construir(p, lado, s)
    return p


def piernas():
    def una(p, lado, s):
        t, c = "thigh" + lado, "shin" + lado
        p.loft([(anillo(s * .062, .004, 1.075, .050, .062, 6), {"hips": 1}),
                (anillo(s * .075, .002, 1.015, .069, .076, 6), {"hips": .4, t: .6}),
                (anillo(s * .078, .000, .930, .068, .074, 6), {t: 1}),
                (anillo(s * .084, -.004, .715, .046, .052, 6), {t: 1}),
                (anillo(s * .085, -.008, .650, .044, .054, 6), {t: .5, c: .5}),
                (anillo(s * .085, -.002, .590, .041, .048, 6), {c: 1}),
                (anillo(s * .086, .004, .530, .040, .046, 6), {c: 1})])
    return espejo(Pieza("Piernas"), una)


def calentadores():
    def una(p, lado, s):
        c = {"shin" + lado: 1}
        p.loft([(anillo(s * .085, .000, .592, .040, .046, 6), c),
                (anillo(s * .085, .000, .600, .058, .066, 6), c),
                (anillo(s * .091, .006, .515, .069, .078, 6), c),
                (anillo(s * .104, .010, .335, .072, .080, 6), c),
                (anillo(s * .120, .012, .085, .110, .122, 6), c),
                (anillo(s * .120, .012, .095, .060, .070, 6), c)])
    return espejo(Pieza("Calentadores"), una)


def zapatos():
    def una(p, lado, s):
        f, x = {"foot" + lado: 1}, s * .122

        def seccion(y, a, alto, base=0.0):     # corte del pie visto de frente
            b = a * .68
            return ([(x - a, y, base), (x + a, y, base), (x + a, y, base + (alto - base) * .5),
                     (x + b, y, alto), (x - b, y, alto), (x - a, y, base + (alto - base) * .5)], f)
        p.loft([seccion(.085, .040, .115), seccion(.060, .050, .150), seccion(-.030, .052, .145),
                seccion(-.105, .060, .085), seccion(-.165, .056, .062), seccion(-.190, .038, .044)])
    return espejo(Pieza("Zapatos"), una)


def brazos():
    def una(p, lado, s):
        u, f = "upper_arm" + lado, "forearm" + lado
        m = lambda q: V((q.x * s, q.y, q.z))
        H, C, M = m(HOMBRO), m(CODO), m(MUNECA)
        p.tubo([H.lerp(C, -.10), H.lerp(C, .10), H.lerp(C, .35), H.lerp(C, .80), C,
                C.lerp(M, .20), C.lerp(M, .45)],
               [(.034, .034), (.042, .042), (.036, .036), (.029, .029), (.029, .031),
                (.027, .028), (.024, .024)],
               [{"chest": .6, u: .4}, {"chest": .2, u: .8}, {u: 1}, {u: 1}, {u: .5, f: .5},
                {f: 1}, {f: 1}], n=6)
    return espejo(Pieza("Brazos"), una)


def mangas():
    def una(p, lado, s):
        f = {"forearm" + lado: 1}
        m = lambda q: V((q.x * s, q.y, q.z))
        C, M = m(CODO), m(MUNECA)
        p.tubo([C.lerp(M, .02), C.lerp(M, .06), C.lerp(M, .45), C.lerp(M, .98), C.lerp(M, 1.02),
                C.lerp(M, .92)],
               [(.036, .036), (.056, .054), (.070, .064), (.086, .076), (.072, .062),
                (.036, .032)], [f] * 6, n=6)
    return espejo(Pieza("Mangas"), una)


def manos():
    def una(p, lado, s):
        h, f = {"hand" + lado: 1}, {"forearm" + lado: 1}
        m = lambda q: V((q.x * s, q.y, q.z))
        C, M, F = m(CODO), m(MUNECA), m(MANO)
        frente = V((0, -1, 0))
        # Manopla con las puntas curvadas hacia delante; el pulgar va aparte.
        p.tubo([C.lerp(M, .85), M.lerp(F, .15), M.lerp(F, .55), M.lerp(F, .95) + frente * .010,
                F + frente * .042],
               [(.022, .020), (.034, .025), (.044, .029), (.039, .026), (.024, .015)],
               [f, h, h, h, h], n=6)
        lat = V((-s, 0, 0))
        p.tubo([M.lerp(F, .25) + lat * .012, M.lerp(F, .50) + lat * .042 + frente * .012,
                M.lerp(F, .75) + lat * .046 + frente * .026],
               [(.013, .012), (.012, .011), (.006, .006)], [h] * 3, n=4)
    return espejo(Pieza("Manos"), una)


# ------------------------------------------------------------------------ pose
def posar(rig):
    esc = bpy.context.scene
    huesos = rig.pose.bones

    def claves(frame):
        for b in huesos:
            b.keyframe_insert("rotation_quaternion", frame=frame)
            b.keyframe_insert("location", frame=frame)
    for b in huesos:
        b.rotation_mode = 'QUATERNION'
    claves(1)

    def apuntar(nombre, d):
        """Gira un hueso hasta que apunte en la direccion d (espacio del rig)."""
        bpy.context.view_layer.update()
        b = huesos[nombre]
        mat = b.matrix.copy()
        q = (b.tail - b.head).normalized().rotation_difference(V(d).normalized())
        nuevo = (q @ mat.to_quaternion()).to_matrix().to_4x4()
        nuevo.translation = mat.translation
        b.matrix = nuevo
        b.scale = (1, 1, 1)

    for nombre, d in POSE:
        apuntar(nombre, d)
    # Baja la cadera para que el pie de apoyo vuelva a tocar el suelo.
    bpy.context.view_layer.update()
    pie = huesos["foot.L"]
    dz = pie.bone.head_local.z - pie.head.z
    cad = huesos["hips"]
    mat = cad.matrix.copy()
    mat.translation.z += dz
    cad.matrix = mat
    claves(20)
    esc.frame_start, esc.frame_end = 1, 20
    esc.frame_set(20)


# El orden importa: primero los padres, luego los hijos.
POSE = [
    ("hips", (.06, .02, 1)), ("spine", (.10, .02, 1)), ("chest", (.06, .06, 1)),
    ("neck", (-.02, -.08, 1)), ("head", (-.10, -.04, 1)),
    ("upper_arm.R", (-.62, .10, -.78)), ("forearm.R", (-.10, -.42, .90)), ("hand.R", (.10, -.30, .95)),
    ("upper_arm.L", (.62, .10, -.78)), ("forearm.L", (.16, -.42, .90)), ("hand.L", (-.05, -.30, .95)),
    ("thigh.L", (.10, -.16, -1)), ("shin.L", (.10, .10, -1)), ("foot.L", (.05, -.92, -.37)),
    ("thigh.R", (-.10, -.22, -1)), ("shin.R", (.02, .55, -1)), ("foot.R", (-.05, -.80, -.80)),
    ("braid_01", (.8, .3, -.35)), ("braid_02", (.8, .2, -.55)), ("braid_03", (.85, .1, -.50)),
    ("braid_04", (.9, 0, -.35)), ("braid_05", (.9, 0, -.35)), ("braid_06", (.7, 0, -.65)),
    ("tail_01", (-.5, .8, .3)), ("tail_02", (-.8, .4, .3)), ("tail_03", (-1, -.1, .1)),
    ("tail_04", (-1, -.2, .4)), ("tail_05", (-.45, -.1, 1)), ("tail_06", (.6, 0, .8)),
]


# -------------------------------------------------------------------- revision
def revisar(objetos):
    """Lista de revision automatica. Mira el resultado en la consola del sistema."""
    total, ok = 0, True
    print("\n%-14s %6s  %s" % ("PIEZA", "TRIS", "PROBLEMAS"))
    for ob in objetos:
        bm = bmesh.new()
        bm.from_mesh(ob.data)
        tris = sum(len(f.verts) - 2 for f in bm.faces)
        total += tris
        malos = []
        abiertas = sum(not e.is_manifold for e in bm.edges)
        if abiertas:
            malos.append(f"{abiertas} aristas non-manifold")
        if bm.calc_volume(signed=True) <= 0:
            malos.append("normales invertidas")
        dobles = len(bmesh.ops.find_doubles(bm, verts=bm.verts, dist=1e-5)["targetmap"])
        if dobles:
            malos.append(f"{dobles} vertices duplicados")
        if any(f.calc_area() < 1e-8 for f in bm.faces):
            malos.append("caras sin area")
        if any(abs(e - 1) > 1e-6 for e in ob.scale):
            malos.append("escala sin aplicar")
        if any(abs(sum(g.weight for g in v.groups) - 1) > 1e-3 for v in ob.data.vertices):
            malos.append("pesos que no suman 1")
        bm.free()
        ok &= not malos
        print("%-14s %6d  %s" % (ob.name, tris, ", ".join(malos) or "ok"))
    print("%-14s %6d  %s\n" % ("TOTAL", total, "TODO OK" if ok else "HAY QUE REVISAR"))
    return ok


def main():
    col = limpiar()
    mat = bpy.data.materials.get("M_Arcilla") or bpy.data.materials.new("M_Arcilla")
    mat.diffuse_color = (.75, .75, .75, 1)
    rig = crear_rig(col)
    piezas = [cabeza(), pelo(), cuernos(), orejas(), trenza(), torso(), lazo(), falda(),
              brazos(), mangas(), manos(), piernas(), calentadores(), zapatos(), cola()]
    objetos = [p.crear(col, rig, mat) for p in piezas]
    posar(rig)
    return revisar(objetos)


main()
