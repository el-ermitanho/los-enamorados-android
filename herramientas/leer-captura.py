#!/usr/bin/env python3
"""Lee una captura Bluetooth de Android (btsnoop_hci.log o el .zip de un informe de errores)
y muestra lo que el celular y el reloj se dijeron por BLE (GATT/ATT).

Sirve para descubrir órdenes nuevas, por ejemplo cómo HryFine cambia la esfera o sube una foto:
- Las tramas del protocolo (DF… del celular, FD… del reloj) salen decodificadas; las de
  subcomando desconocido se marcan con «¿NUEVO?».
- Lo que no es trama (p. ej. una imagen partida en mil escrituras) se agrupa en un bloque con el
  total de bytes; con --volcar CARPETA se guarda junto en un archivo por característica.

Uso:
    python herramientas/leer-captura.py captura.log
    python herramientas/leer-captura.py bugreport.zip --volcar salida/
    python herramientas/leer-captura.py captura.log --todo      # sin agrupar

Sin dependencias: solo la biblioteca estándar.
"""
from __future__ import annotations

import argparse
import io
import os
import struct
import sys
import zipfile
from dataclasses import dataclass, field

# --- Protocolo del reloj (copia mínima de Protocolo.kt, para nombrar lo ya conocido) ---------

SUBCOMANDOS_AJUSTES = {
    0x01: "hora", 0x02: "alarma", 0x03: "sedentarismo", 0x0B: "buscar reloj",
    0x0C: "interruptores de avisos", 0x0D: "ritmo cardiaco", 0x0E: "presión",
    0x11: "llamada", 0x12: "mensaje", 0x1A: "formato 12/24 h", 0x1B: "unidades",
    0x1C: "oxígeno", 0x1D: "clima", 0x21: "tomar agua",
}
CATEGORIAS = {0x02: "ajustes", 0x0C: "control"}

NOMBRES_UUID = {
    "180F": "batería", "180A": "info", "2A19": "nivel batería", "2902": "CCCD",
    "6E400001-B5A3-F393-E0A9-E50E24DCCA9F": "UART reloj",
    "6E400002-B5A3-F393-E0A9-E50E24DCCA9F": "RX (celular→reloj)",
    "6E400003-B5A3-F393-E0A9-E50E24DCCA9F": "TX (reloj→celular)",
}

ATT_CID = 0x0004
OPS = {
    0x01: "error", 0x02: "MTU pide", 0x04: "busca descriptores", 0x05: "descriptores",
    0x08: "busca características", 0x09: "características", 0x10: "busca servicios", 0x11: "servicios", 0x03: "MTU responde", 0x0A: "lee", 0x0B: "lectura",
    0x0C: "lee largo", 0x0D: "lectura larga", 0x12: "escribe", 0x13: "escritura ok",
    0x16: "escribe por partes", 0x17: "parte ok", 0x18: "ejecuta escritura", 0x19: "ejecutada",
    0x1B: "aviso", 0x1D: "indicación", 0x1E: "indicación ok", 0x52: "escribe sin respuesta",
}
# Operaciones que llevan datos de una característica (handle + valor) y conviene mostrar.
OPS_DATOS = {0x12, 0x52, 0x1B, 0x1D, 0x0B, 0x16}


# --- Lectura del archivo ---------------------------------------------------------------------

@dataclass
class Registro:
    tiempo_us: int
    recibido: bool  # True: del controlador al celular (lo que llega del reloj)
    datos: bytes


def abrir(ruta: str) -> list[bytes]:
    """Devuelve el contenido de cada btsnoop: el archivo mismo o los que vengan dentro de un .zip."""
    if zipfile.is_zipfile(ruta):
        with zipfile.ZipFile(ruta) as z:
            nombres = sorted(n for n in z.namelist() if "btsnoop" in os.path.basename(n).lower())
            if not nombres:
                sys.exit("El .zip no trae ningún btsnoop_hci.log (¿estaba activado el registro HCI?)")
            for n in nombres:
                print(f"# dentro del zip: {n}", file=sys.stderr)
            return [z.read(n) for n in nombres]
    with open(ruta, "rb") as f:
        return [f.read()]


def leer_btsnoop(contenido: bytes) -> list[Registro]:
    if contenido[:8] != b"btsnoop\0":
        sys.exit("No es un archivo btsnoop (falta la cabecera «btsnoop»).")
    _version, enlace = struct.unpack(">II", contenido[8:16])
    if enlace not in (1001, 1002):
        sys.exit(f"Tipo de enlace {enlace} no soportado (se esperaba 1001 o 1002).")
    registros, pos = [], 16
    while pos + 24 <= len(contenido):
        _orig, incluido, banderas, _perdidos, tiempo = struct.unpack(">IIIIq", contenido[pos:pos + 24])
        pos += 24
        datos = contenido[pos:pos + incluido]
        pos += incluido
        if enlace == 1001:  # sin byte de tipo H4: deducirlo de las banderas
            tipo = 0x04 if banderas & 2 else 0x02  # solo nos interesan ACL
            if banderas & 2:
                continue
            datos = bytes([tipo]) + datos
        registros.append(Registro(tiempo, bool(banderas & 1), datos))
    return registros


# --- ACL → L2CAP → ATT -----------------------------------------------------------------------

@dataclass
class PaqueteAtt:
    tiempo_us: int
    recibido: bool
    conexion: int
    pdu: bytes


def extraer_att(registros: list[Registro]) -> list[PaqueteAtt]:
    """Arma los paquetes L2CAP (que pueden venir partidos en varios ACL) y deja los del canal ATT."""
    pendientes: dict[tuple[int, bool], tuple[int, int, bytearray]] = {}
    salida = []
    for r in registros:
        d = r.datos
        if len(d) < 5 or d[0] != 0x02:
            continue
        cabecera, largo = struct.unpack("<HH", d[1:5])
        conexion, pb = cabecera & 0x0FFF, (cabecera >> 12) & 0x3
        carga = d[5:5 + largo]
        clave = (conexion, r.recibido)
        if pb == 0x1:  # continuación
            if clave not in pendientes:
                continue
            t, total, buf = pendientes[clave]
            buf += carga
        else:
            if len(carga) < 4:
                continue
            total = struct.unpack("<H", carga[:2])[0] + 4
            t, buf = r.tiempo_us, bytearray(carga)
        if len(buf) >= total:
            pendientes.pop(clave, None)
            cid = struct.unpack("<H", buf[2:4])[0]
            if cid == ATT_CID:
                salida.append(PaqueteAtt(t, r.recibido, conexion, bytes(buf[4:total])))
        else:
            pendientes[clave] = (t, total, buf)
    return salida


def uuid_texto(b: bytes) -> str:
    if len(b) == 2:
        return "%04X" % struct.unpack("<H", b)[0]
    if len(b) == 16:
        h = b[::-1].hex().upper()
        return f"{h[:8]}-{h[8:12]}-{h[12:16]}-{h[16:20]}-{h[20:]}"
    return b.hex().upper()


def nombre_uuid(u: str) -> str:
    if u in NOMBRES_UUID:
        return f"{u} {NOMBRES_UUID[u]}"
    if len(u) == 36 and u.endswith("-0000-1000-8000-00805F9B34FB") and u.startswith("0000"):
        corto = u[4:8]
        return f"{corto} {NOMBRES_UUID[corto]}" if corto in NOMBRES_UUID else corto
    return u


@dataclass
class Mapa:
    """Lo que se aprende del descubrimiento de servicios: handle → característica y servicio."""
    servicios: list[tuple[int, int, str]] = field(default_factory=list)
    caracteristicas: dict[int, str] = field(default_factory=dict)

    def aprender(self, pdu: bytes) -> None:
        op = pdu[0]
        if op == 0x11 and len(pdu) > 2:  # Read By Group Type: servicios
            n = pdu[1]
            for i in range(2, len(pdu) - n + 1, n):
                ini, fin = struct.unpack("<HH", pdu[i:i + 4])
                self.servicios.append((ini, fin, uuid_texto(pdu[i + 4:i + n])))
        elif op == 0x09 and len(pdu) > 2:  # Read By Type: declaraciones de característica
            n = pdu[1]
            for i in range(2, len(pdu) - n + 1, n):
                if n in (7, 21):
                    valor = struct.unpack("<H", pdu[i + 3:i + 5])[0]
                    self.caracteristicas[valor] = uuid_texto(pdu[i + 5:i + n])
        elif op == 0x05 and len(pdu) > 2:  # Find Information: descriptores
            paso = 4 if pdu[1] == 1 else 18
            for i in range(2, len(pdu) - paso + 1, paso):
                h = struct.unpack("<H", pdu[i:i + 2])[0]
                self.caracteristicas.setdefault(h, uuid_texto(pdu[i + 2:i + paso]))

    def describir(self, handle: int) -> str:
        partes = []
        servicio = next((u for ini, fin, u in self.servicios if ini <= handle <= fin), None)
        if servicio:
            partes.append(nombre_uuid(servicio).split(" ")[0][:8])
        if handle in self.caracteristicas:
            partes.append(nombre_uuid(self.caracteristicas[handle]))
        return f"0x{handle:04X}" + (f" [{' / '.join(partes)}]" if partes else "")


# --- Tramas del protocolo DF/FD --------------------------------------------------------------

def hex_(b: bytes, maximo: int = 48) -> str:
    s = " ".join("%02X" % x for x in b[:maximo])
    return s + (f" … (+{len(b) - maximo})" if len(b) > maximo else "")


def describir_trama(t: bytes) -> str:
    """Nombra una trama DF (celular) o FD (reloj). Las de subcomando desconocido llevan «¿NUEVO?»."""
    if len(t) >= 7 and t[0] == 0xDF:
        cat, sub = t[4], t[6]
        datos = t[9:]
        nombre = SUBCOMANDOS_AJUSTES.get(sub) if cat == 0x02 else None
        marca = nombre or "¿NUEVO?"
        return f"DF cat {cat:02X}({CATEGORIAS.get(cat, '¿?')}) sub {sub:02X} {marca} · {len(datos)} B datos: {hex_(datos)}"
    if len(t) >= 6 and t[0] == 0xFD:
        cat, sub = t[4], t[5]
        conocido = (cat == 0x02 and sub in SUBCOMANDOS_AJUSTES) or cat == 0x0C
        marca = SUBCOMANDOS_AJUSTES.get(sub, "") if cat == 0x02 else ("botón" if cat == 0x0C else "")
        return f"FD cat {cat:02X} sub {sub:02X} {marca or ''}{'' if conocido else '¿NUEVO?'} · {hex_(t[6:])}"
    return ""


def largo_trama(t: bytes) -> int | None:
    if len(t) >= 3 and t[0] in (0xDF, 0xFD):
        return struct.unpack(">H", t[1:3])[0] + 4
    return None


# --- Línea de tiempo -------------------------------------------------------------------------

@dataclass
class Bloque:
    """Escrituras o avisos seguidos al mismo handle que no son tramas (p. ej. una imagen)."""
    inicio: float
    fin: float
    conexion: int
    sentido: str
    op: int
    handle: int
    veces: int = 0
    bytes_: int = 0
    primeros: list[bytes] = field(default_factory=list)
    ultimo: bytes = b""


def analizar(paquetes: list[PaqueteAtt], todo: bool, volcar: str | None) -> None:
    mapas: dict[int, Mapa] = {}
    volcados: dict[tuple[int, str, int], bytearray] = {}
    armando: dict[tuple[int, int, bool], bytearray] = {}
    resumen: dict[str, int] = {}
    t0 = paquetes[0].tiempo_us if paquetes else 0
    bloque: Bloque | None = None

    def cerrar_bloque():
        nonlocal bloque
        if not bloque:
            return
        b = bloque
        print(f"{b.inicio:9.3f}s {b.sentido} {OPS.get(b.op, hex(b.op))} {mapas[b.conexion].describir(b.handle)}"
              f" ×{b.veces} = {b.bytes_} bytes en {b.fin - b.inicio:.1f} s")
        for p in b.primeros:
            print(f"           primeros: {hex_(p, 32)}")
        if b.veces > len(b.primeros):
            print(f"           último:   {hex_(b.ultimo, 32)}")
        bloque = None

    for p in paquetes:
        c = p.conexion
        mapa = mapas.setdefault(c, Mapa())
        pdu = p.pdu
        if not pdu:
            continue
        op = pdu[0]
        mapa.aprender(pdu)
        t = (p.tiempo_us - t0) / 1e6
        sentido = "←" if p.recibido else "→"
        nombre_op = OPS.get(op, f"op {op:02X}")
        resumen[nombre_op] = resumen.get(nombre_op, 0) + 1

        if op in (0x02, 0x03) and len(pdu) >= 3:
            cerrar_bloque()
            print(f"{t:9.3f}s {sentido} {nombre_op}: {struct.unpack('<H', pdu[1:3])[0]}")
            continue
        if op == 0x01 and len(pdu) >= 5:
            cerrar_bloque()
            pedido, h, cod = pdu[1], struct.unpack("<H", pdu[2:4])[0], pdu[4]
            print(f"{t:9.3f}s {sentido} error {cod:02X} a «{OPS.get(pedido, hex(pedido))}» en {mapa.describir(h)}")
            continue
        if op not in OPS_DATOS or len(pdu) < 3:
            continue

        if op == 0x0B:  # una lectura no trae handle: solo se cuenta
            continue
        handle = struct.unpack("<H", pdu[1:3])[0]
        valor = pdu[5:] if op == 0x16 else pdu[3:]
        if volcar:
            clave_v = (c, "recibe" if p.recibido else "envia", handle)
            volcados.setdefault(clave_v, bytearray()).extend(valor)

        # Armar tramas DF/FD que llegan partidas en varias escrituras o avisos.
        clave = (c, handle, p.recibido)
        if clave in armando:
            armando[clave] += valor
            trama = armando[clave]
        else:
            trama = bytearray(valor)
        total = largo_trama(bytes(trama))
        if total is not None and len(trama) < total:
            armando[clave] = trama
            continue
        armando.pop(clave, None)
        texto = describir_trama(bytes(trama)) if total is not None else ""

        if texto or todo:
            cerrar_bloque()
            detalle = texto or hex_(bytes(trama))
            print(f"{t:9.3f}s {sentido} {nombre_op} {mapa.describir(handle)}: {detalle}")
            continue

        # Datos sin formato de trama: agrupar.
        if bloque and (bloque.conexion, bloque.handle, bloque.op, bloque.sentido) == (c, handle, op, sentido):
            bloque.veces += 1
            bloque.bytes_ += len(valor)
            bloque.fin = t
            bloque.ultimo = bytes(valor)
            if len(bloque.primeros) < 3:
                bloque.primeros.append(bytes(valor))
        else:
            cerrar_bloque()
            bloque = Bloque(t, t, c, sentido, op, handle, 1, len(valor), [bytes(valor)], bytes(valor))
    cerrar_bloque()
    for (c, h, recibido), resto in armando.items():
        print(f"(trama incompleta al final, {'←' if recibido else '→'} {mapas[c].describir(h)}: {hex_(bytes(resto))})")

    print("\n# Resumen de operaciones ATT")
    for nombre, n in sorted(resumen.items(), key=lambda x: -x[1]):
        print(f"  {nombre}: {n}")
    for c, mapa in mapas.items():
        if mapa.servicios:
            print(f"\n# Servicios de la conexión 0x{c:03X}")
            for ini, fin, u in mapa.servicios:
                print(f"  0x{ini:04X}–0x{fin:04X} {nombre_uuid(u)}")
                for h, cu in sorted(mapa.caracteristicas.items()):
                    if ini <= h <= fin and cu != "2902":
                        print(f"      0x{h:04X} {nombre_uuid(cu)}")
    if not any(m.servicios for m in mapas.values()):
        print("\n(No se vio el descubrimiento de servicios: los handles salen sin nombre. "
              "Para verlo, fuerza la detención de HryFine antes de empezar a capturar.)")

    if volcar:
        os.makedirs(volcar, exist_ok=True)
        for (c, sentido, h), datos in volcados.items():
            ruta = os.path.join(volcar, f"con{c:03X}_{sentido}_h{h:04X}.bin")
            with open(ruta, "wb") as f:
                f.write(datos)
            print(f"volcado: {ruta} ({len(datos)} bytes)", file=sys.stderr)


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("captura", help="btsnoop_hci.log o el .zip del informe de errores")
    ap.add_argument("--todo", action="store_true", help="no agrupar: una línea por cada paquete")
    ap.add_argument("--volcar", metavar="CARPETA", help="guardar los datos de cada característica en .bin")
    a = ap.parse_args(argv)
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    paquetes = []
    for contenido in abrir(a.captura):
        paquetes += extraer_att(leer_btsnoop(contenido))
    if not paquetes:
        sys.exit("La captura no trae tráfico BLE (ATT). ¿Era el registro completo y no el «filtrado»?")
    analizar(paquetes, a.todo, a.volcar)


if __name__ == "__main__":
    main()
