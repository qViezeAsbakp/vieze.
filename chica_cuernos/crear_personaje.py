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
from math import cos, sin, pi, radians
from mathutils import Quaternion, Vector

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
# Trenza izquierda (la derecha es su espejo): nudo grande, 5 bloques y punta.
TRENZA = [(.055, .070, 1.535), (.120, .120, 1.475), (.135, .150, 1.405), (.142, .165, 1.337),
          (.150, .175, 1.269), (.158, .185, 1.201), (.168, .200, 1.133), (.190, .240, 1.000)]
HOMBRO, CODO, MUNECA = V((.095, .01, 1.385)), V((.235, .02, 1.225)), V((.384, -.002, 1.054))
MANO = MUNECA + (MUNECA - CODO).normalized() * .085
CADERA, RODILLA, TOBILLO = V((.080, 0, 1.03)), V((.098, -.008, .65)), V((.132, .015, .10))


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
        hueso("foot" + lado, m(TOBILLO), m(V((.135, -.15, .03))), "shin" + lado)
        for i, (a, b) in enumerate(zip(TRENZA, TRENZA[1:]), 1):
            padre = "head" if i == 1 else f"braid_{i-1:02d}{lado}"
            hueso(f"braid_{i:02d}{lado}", m(V(a)), m(V(b)), padre)
    bpy.ops.object.mode_set(mode='OBJECT')
    rig.show_in_front = True
    return rig


# ----------------------------------------------------------------------- malla
def cabeza():
    p = Pieza("Cabeza")
    h = {"head": 1}
    # Media cara, de la barbilla a la frente. Por debajo de la linea de la nariz
    # las caras salen en abanico; por encima hay dos filas lisas para los ojos.
    c = [(0, 1.484), (.038, 1.508), (.060, 1.534), (.067, 1.554), (.068, 1.574),
         (.068, 1.614), (.050, 1.664), (0, 1.672)]
    cont = c + [(-x, z) for x, z in reversed(c[1:-1])]
    n = len(cont)

    def corte(k, y0, curva):
        return [(x * k, y0 + curva * abs(x), 1.58 + (z - 1.58) * k) for x, z in cont]
    base = len(p.v)
    p.loft([(corte(1, -.101, .34), h), (corte(1.10, -.030, 0), h),
            (corte(1.10, .040, 0), h), (corte(.80, .090, 0), h)])
    p.f.remove(tuple(range(base, base + n)))            # cambia la tapa por la cara
    nariz, entrecejo = len(p.v), len(p.v) + 1
    p.v += [V((0, -.110, 1.560)), V((0, -.108, 1.614))]
    p.w += [h, h]
    for lado in ([0, 1, 2, 3, 4, 5, 6, 7], [0, 13, 12, 11, 10, 9, 8, 7]):
        for a, b in zip(lado[:4], lado[1:5]):
            p.f.append((nariz, a, b))
        p.f.append((nariz, lado[4], lado[5], entrecejo))
        p.f.append((entrecejo, lado[5], lado[6], lado[7]))
    p.loft([(anillo(0, .005, 1.375, .042, .036, 6), {"chest": 1}),
            (anillo(0, .000, 1.430, .031, .030, 6), {"neck": 1}),
            (anillo(0, .000, 1.510, .031, .030, 6), {"head": 1})])
    return p


def pelo():
    p = Pieza("Pelo")
    h = {"head": 1}
    # Placa frontal de una pieza: pico central, dos huecos para los ojos, paneles
    # hasta la barbilla y una punta exterior sobre cada oreja. Cada mitad es plana,
    # asi que basta un n-gon por lado y queda un unico pliegue en el centro.
    m = [(0, 1.708), (.026, 1.706), (.058, 1.690), (.082, 1.642), (.112, 1.556), (.092, 1.572),
         (.096, 1.528), (.088, 1.488), (.036, 1.466), (.054, 1.518), (.064, 1.560),
         (.063, 1.600), (.036, 1.640), (.024, 1.598), (.013, 1.586), (0, 1.578)]
    borde = m + [(-x, z) for x, z in reversed(m[1:-1])]
    n, u = len(borde), len(m) - 1

    def y(x, z):
        return -.124 + .36 * abs(x) + .20 * (z - 1.56)
    p.v += [V((x, y(x, z), z)) for x, z in borde]
    p.v += [V((x * .985, y(x, z) + .012, z)) for x, z in borde]
    p.w += [h] * (2 * n)
    der, izq = list(range(u + 1)), list(range(u, n)) + [0]
    p.f += [tuple(der), tuple(izq), tuple(i + n for i in der), tuple(i + n for i in izq)]
    p.f += [(i, (i + 1) % n, (i + 1) % n + n, i + n) for i in range(n)]
    # Casco por detras de la placa.
    arco = [(-.078, 1.495), (-.096, 1.570), (-.084, 1.640), (-.056, 1.688), (0, 1.704),
            (.056, 1.688), (.084, 1.640), (.096, 1.570), (.078, 1.495)]

    def casco(y0, k, dz):
        return ([(x * k, y0, 1.58 + (z - 1.58) * k + dz) for x, z in arco], h)
    p.loft([casco(-.082, .96, 0), casco(.010, 1.04, 0), casco(.075, 1.0, -.005),
            casco(.115, .72, -.01)])
    return p


def cuernos():
    p = Pieza("Cuernos")
    for s in (1, -1):      # salen hacia fuera, suben y cierran hacia dentro y delante
        p.tubo([(s * x, y, z) for x, y, z in
                [(.058, .010, 1.648), (.100, .008, 1.658), (.130, .002, 1.682),
                 (.142, -.012, 1.722), (.124, -.036, 1.764), (.078, -.066, 1.788)]],
               [(.027, .027), (.031, .031), (.035, .035), (.036, .036), (.028, .028), (.007, .007)],
               [{"head": 1}] * 6, n=8, giro=pi / 8)
    return p


def orejas():
    p = Pieza("Orejas")
    for s in (1, -1):      # bloques caidos, justo debajo de los cuernos
        p.tubo([(s * .080, .012, 1.614), (s * .134, .006, 1.584), (s * .168, .002, 1.584)],
               [(.030, .024), (.044, .028), (.016, .012)], [{"head": 1}] * 3, n=4, giro=pi / 4)
    return p


def trenzas():
    def una(p, lado, s):
        P = [V((x * s, y, z)) for x, y, z in TRENZA]
        b = lambda i: {f"braid_{i:02d}{lado}": 1}
        p.tubo([P[0], P[0].lerp(P[1], .55), P[1] + (P[1] - P[0]) * .10],       # nudo
               [(.044, .046), (.082, .066), (.056, .046)], [b(1)] * 3, n=4, giro=pi / 4)
        for i in range(1, 6):              # bloques, girados de forma alterna
            A, B = P[i], P[i + 1]
            p.tubo([A.lerp(B, -.12), A.lerp(B, .22), A.lerp(B, .70), A.lerp(B, 1.06)],
                   [(.034, .031), (.050, .044), (.049, .043), (.032, .029)],
                   [b(i + 1)] * 4, n=8, giro=pi / 8 if i % 2 else 0)
        A, B = P[6], P[7]
        if s > 0:                          # punta izquierda: bloque hexagonal
            p.tubo([A.lerp(B, -.08), A.lerp(B, .32), A.lerp(B, .72), A.lerp(B, 1.05)],
                   [(.030, .026), (.082, .046), (.084, .048), (.044, .030)],
                   [b(7)] * 4, n=4, giro=pi / 4)
        else:                              # punta derecha: brocha plana y curvada
            t = (B - A).normalized()
            lat = V((0, 1, 0)).cross(t).normalized()
            prof = t.cross(lat).normalized()

            def corte(c, eje, ancho, g):
                q = [c + eje * ancho * k / 2 for k in (-2, -1, 0, 1, 2)]
                return ([v + prof * g for v in q] + [v - prof * g for v in reversed(q)], b(7))
            fuera = lat if lat.x < 0 else -lat
            p.loft([corte(A - t * .008, fuera, .026, .020),
                    corte(A + t * .084, (fuera - t * .30).normalized(), .037, .020),
                    corte(A + t * .118 + fuera * .050, (fuera * .45 - t).normalized(),
                          .046, .012)])
    return espejo(Pieza("Trenzas"), una)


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
    p.loft([rect(-.030, .094, 1.278, 1.392, .012), rect(-.085, .090, 1.280, 1.384, .014),
            rect(-.104, .074, 1.296, 1.368, .010)])
    return p


def lazo():
    p = Pieza("Lazo")
    c = {"chest": 1}
    p.loft([(anillo(0, .004, 1.392, .066, .054), c), (anillo(0, .002, 1.418, .050, .046), c),
            (anillo(0, .002, 1.432, .043, .040), c)])
    p.tubo([(0, -.050, 1.416), (0, -.072, 1.412), (0, -.080, 1.410)],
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
            (anillo(0, .004, 1.112, .144, .116), h), (anillo(0, .004, 1.108, .126, .098), h)])
    n = 24

    def tablas(z, rx, ry, prof):
        """Anillo en zigzag: los vertices alternos se hunden y forman las tablas."""
        return [(rx * (1 - prof * (k % 2)) * sin(2 * pi * k / n),
                 .004 - ry * (1 - prof * (k % 2)) * cos(2 * pi * k / n), z) for k in range(n)]
    # Baja por fuera y vuelve por dentro: malla cerrada con grosor.
    p.loft([(tablas(1.135, .108, .082, 0), h), (tablas(1.122, .118, .091, .02), h),
            (tablas(.985, .222, .192, .10), h), (tablas(.985, .214, .184, .10), h),
            (tablas(1.112, .110, .083, .02), h)])
    return p


def espejo(p, construir):
    for lado, s in ((".L", 1), (".R", -1)):
        construir(p, lado, s)
    return p


def piernas():
    def una(p, lado, s):
        t, c = "thigh" + lado, "shin" + lado
        p.loft([(anillo(s * .062, .004, 1.075, .050, .062, 6), {"hips": 1}),
                (anillo(s * .083, .002, 1.015, .080, .086, 6), {"hips": .4, t: .6}),
                (anillo(s * .087, .000, .930, .080, .084, 6), {t: 1}),
                (anillo(s * .097, -.004, .715, .054, .060, 6), {t: 1}),
                (anillo(s * .098, -.010, .650, .054, .066, 6), {t: .5, c: .5}),
                (anillo(s * .099, -.002, .595, .049, .056, 6), {c: 1}),
                (anillo(s * .100, .004, .530, .046, .052, 6), {c: 1})])
    return espejo(Pieza("Piernas"), una)


def calentadores():
    def una(p, lado, s):
        c = {"shin" + lado: 1}
        p.loft([(anillo(s * .099, .000, .588, .048, .054, 6), c),
                (anillo(s * .099, .000, .600, .064, .072, 6), c),
                (anillo(s * .104, .006, .515, .078, .086, 6), c),
                (anillo(s * .117, .010, .335, .082, .090, 6), c),
                (anillo(s * .134, .012, .085, .126, .134, 6), c),
                (anillo(s * .134, .012, .097, .070, .080, 6), c)])
    return espejo(Pieza("Calentadores"), una)


def zapatos():
    def una(p, lado, s):
        f, x = {"foot" + lado: 1}, s * .135

        def seccion(y, a, alto, base=0.0):     # corte del pie visto de frente
            b = a * .68
            return ([(x - a, y, base), (x + a, y, base), (x + a, y, base + (alto - base) * .5),
                     (x + b, y, alto), (x - b, y, alto), (x - a, y, base + (alto - base) * .5)], f)
        p.loft([seccion(.095, .046, .120), seccion(.068, .060, .160), seccion(-.040, .064, .155),
                seccion(-.125, .074, .092), seccion(-.190, .068, .070), seccion(-.218, .046, .050)])
    return espejo(Pieza("Zapatos"), una)


def brazos():
    def una(p, lado, s):
        u, f = "upper_arm" + lado, "forearm" + lado
        m = lambda q: V((q.x * s, q.y, q.z))
        H, C, M = m(HOMBRO), m(CODO), m(MUNECA)
        p.tubo([H.lerp(C, -.12), H.lerp(C, .06), H.lerp(C, .30), H.lerp(C, .80), C,
                C.lerp(M, .20), C.lerp(M, .45)],
               [(.030, .030), (.044, .042), (.046, .043), (.038, .037), (.034, .035),
                (.030, .030), (.024, .024)],
               [{"chest": .6, u: .4}, {"chest": .2, u: .8}, {u: 1}, {u: 1}, {u: .5, f: .5},
                {f: 1}, {f: 1}], n=8, giro=pi / 8)
    return espejo(Pieza("Brazos"), una)


def mangas():
    def una(p, lado, s):
        f = {"forearm" + lado: 1}
        m = lambda q: V((q.x * s, q.y, q.z))
        C, M = m(CODO), m(MUNECA)
        # Estrecha en el codo, ancha en la muneca y con bisel antes de la mano.
        p.tubo([C.lerp(M, -.06), C.lerp(M, .84), C.lerp(M, 1.00), C.lerp(M, 1.05)],
               [(.056, .042), (.092, .056), (.058, .042), (.055, .039)], [f] * 4,
               n=8, giro=pi / 8)
    return espejo(Pieza("Mangas"), una)


def manos():
    def una(p, lado, s):
        h, f = {"hand" + lado: 1}, {"forearm" + lado: 1}
        m = lambda q: V((q.x * s, q.y, q.z))
        C, M, F = m(CODO), m(MUNECA), m(MANO)
        frente = V((0, -1, 0))
        # Manopla en bloque, sin dedos, con la punta doblada hacia delante.
        p.tubo([C.lerp(M, .92), M.lerp(F, .12), M.lerp(F, .62), M.lerp(F, .98) + frente * .014,
                M.lerp(F, 1.02) + frente * .050],
               [(.030, .024), (.062, .043), (.064, .045), (.048, .036), (.034, .009)],
               [f, h, h, h, h], n=8, giro=pi / 8)
    return espejo(Pieza("Manos"), una)


# ------------------------------------------------------------------------ pose
def posar(rig, zapatos):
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

    for nombre, (der, cam, arriba), giro in POSE:
        d = DERECHA * der + CAMARA * cam + V((0, 0, arriba))
        apuntar(nombre, d)
        if giro:
            bpy.context.view_layer.update()
            b = huesos[nombre]
            mat = b.matrix.copy()
            q = Quaternion((b.tail - b.head).normalized(), radians(giro))
            nuevo = (q @ mat.to_quaternion()).to_matrix().to_4x4()
            nuevo.translation = mat.translation
            b.matrix = nuevo
            b.scale = (1, 1, 1)
    # Mueve la cadera en vertical hasta que la suela mas baja toque el suelo (Z = 0).
    bpy.context.view_layer.update()
    ev = zapatos.evaluated_get(bpy.context.evaluated_depsgraph_get())
    dz = -min((ev.matrix_world @ v.co).z for v in ev.data.vertices)
    cad = huesos["hips"]
    mat = cad.matrix.copy()
    mat.translation.z += dz
    cad.matrix = mat
    claves(20)
    esc.frame_start, esc.frame_end = 1, 20
    esc.frame_set(20)


# Pose escrita tal como se ve en la imagen de referencia:
#   (hueso, (hacia la derecha de la imagen, hacia la camara, hacia arriba), giro propio)
# El orden importa: primero los padres, luego los hijos.
ANGULO = radians(-25)                       # desde donde mira la camara de la referencia
DERECHA = V((cos(ANGULO), -sin(ANGULO), 0))
CAMARA = V((-sin(ANGULO), -cos(ANGULO), 0))
POSE = [
    ("hips", (.15, 0, 1), 0), ("spine", (.24, 0, 1), 0), ("chest", (.20, 0, 1), 0),
    ("neck", (.20, .10, 1), 0), ("head", (-.10, .06, 1), 20),
    ("upper_arm.R", (-.62, -.30, -.70), 0), ("forearm.R", (-.02, .25, 1), 75), ("hand.R", (.10, .25, 1), 0),
    ("upper_arm.L", (.22, .45, -.75), 0), ("forearm.L", (.26, .10, 1), 45), ("hand.L", (.05, .15, 1), 0),
    ("thigh.L", (-.16, .32, -1), 0), ("shin.L", (.24, -.14, -1), 0), ("foot.L", (-.80, .70, -.452), 0),
    ("thigh.R", (-.06, .25, -1), 0), ("shin.R", (.12, -.80, -1), 0), ("foot.R", (-.12, .80, -.75), 0),
    ("braid_01.L", (.80, -.60, -.50), 0), ("braid_02.L", (.95, -.55, -.45), 0),
    ("braid_03.L", (.80, -.20, -.60), 0), ("braid_04.L", (.95, 0, -.25), 0),
    ("braid_05.L", (.95, .10, -.25), 0), ("braid_06.L", (.90, .10, -.35), 0),
    ("braid_07.L", (.25, .10, -1), -40),
    ("braid_01.R", (-.25, -.90, -.90), 0), ("braid_02.R", (-.15, -.70, -1), 0),
    ("braid_03.R", (-.85, -.45, -.90), 0), ("braid_04.R", (-1, -.25, -.45), 0),
    ("braid_05.R", (-1, -.12, -.10), 0), ("braid_06.R", (-.95, 0, .15), 0),
    ("braid_07.R", (-.55, 0, .80), 0),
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
    piezas = [cabeza(), pelo(), cuernos(), orejas(), trenzas(), torso(), lazo(), falda(),
              brazos(), mangas(), manos(), piernas(), calentadores(), zapatos()]
    objetos = [p.crear(col, rig, mat) for p in piezas]
    posar(rig, next(o for o in objetos if o.name.startswith("Zapatos")))
    return revisar(objetos)


main()
