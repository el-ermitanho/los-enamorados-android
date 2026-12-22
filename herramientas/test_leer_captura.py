"""Pruebas de leer-captura.py con una captura btsnoop armada a mano.

    python -m unittest herramientas/test_leer_captura.py
"""
import contextlib
import importlib.util
import io
import os
import sys
import struct
import tempfile
import unittest
import zipfile

_ruta = os.path.join(os.path.dirname(__file__), "leer-captura.py")
_spec = importlib.util.spec_from_file_location("leer_captura", _ruta)
lc = importlib.util.module_from_spec(_spec)
sys.modules["leer_captura"] = lc
_spec.loader.exec_module(lc)

CONEXION = 0x040


def trama_df(cat, sub, datos=b""):
    """Igual que Protocolo.trama en Kotlin."""
    largo = len(datos) + 5
    sin = bytes([0xDF, largo >> 8, largo & 0xFF, 0, cat, 1, sub, len(datos) >> 8, len(datos) & 0xFF]) + datos
    suma = sum(b for i, b in enumerate(sin) if i != 3) & 0xFF
    return sin[:3] + bytes([suma]) + sin[4:]


def acl(pdu, primero=True):
    """Un paquete ACL (H4) con L2CAP en el canal ATT."""
    l2 = struct.pack("<HH", len(pdu), 4) + pdu
    return acl_crudo(l2, 0x2 if primero else 0x1)


def acl_crudo(carga, pb):
    return bytes([0x02]) + struct.pack("<HH", CONEXION | (pb << 12), len(carga)) + carga


def btsnoop(paquetes):
    """paquetes: lista de (recibido, bytes H4)."""
    out = bytearray(b"btsnoop\0" + struct.pack(">II", 1, 1002))
    for i, (recibido, d) in enumerate(paquetes):
        out += struct.pack(">IIIIq", len(d), len(d), 1 if recibido else 0, 0, 0x00E03AB44A676000 + i * 10_000)
        out += d
    return bytes(out)


def uuid128(texto):
    return bytes.fromhex(texto.replace("-", ""))[::-1]


def captura_de_prueba():
    uart = uuid128("6E400001-B5A3-F393-E0A9-E50E24DCCA9F")
    rx = uuid128("6E400002-B5A3-F393-E0A9-E50E24DCCA9F")
    servicios = bytes([0x11, 20]) + struct.pack("<HH", 0x0010, 0x0016) + uart
    servicios_ff = bytes([0x11, 6]) + struct.pack("<HHH", 0x0020, 0x0024, 0xFF12)
    caracts = bytes([0x09, 21]) + struct.pack("<HBH", 0x0011, 0x0C, 0x0012) + rx
    caract_ff = bytes([0x09, 7]) + struct.pack("<HBHH", 0x0021, 0x0C, 0x0022, 0xFF13)

    vibrar = trama_df(0x02, 0x0B, b"\x01")
    esfera = trama_df(0x02, 0x30, b"\x03")  # subcomando inventado: debe salir «¿NUEVO?»
    larga = trama_df(0x02, 0x12, bytes(range(40)))  # partida en dos escrituras
    respuesta = bytes.fromhex("FD 00 05 00 02 30 00 03 01")

    p = [
        (False, acl(b"\x02" + struct.pack("<H", 247))),
        (True, acl(b"\x03" + struct.pack("<H", 256))),
        (True, acl(servicios)),
        (True, acl(servicios_ff)),
        (True, acl(caracts)),
        (True, acl(caract_ff)),
        (False, acl(b"\x52" + struct.pack("<H", 0x12) + vibrar)),
        (False, acl(b"\x12" + struct.pack("<H", 0x12) + esfera)),
        (True, acl(b"\x1B" + struct.pack("<H", 0x14) + respuesta)),
        (False, acl(b"\x52" + struct.pack("<H", 0x12) + larga[:20])),
        (False, acl(b"\x52" + struct.pack("<H", 0x12) + larga[20:])),
    ]
    # Una «imagen»: 50 escrituras de 200 bytes a FF13.
    for i in range(50):
        p.append((False, acl(b"\x52" + struct.pack("<H", 0x22) + bytes([i]) * 200)))
    # Un ATT partido en dos paquetes ACL.
    l2 = struct.pack("<HH", 3 + len(vibrar), 4) + b"\x52" + struct.pack("<H", 0x12) + vibrar
    p.append((False, acl_crudo(l2[:6], 0x2)))
    p.append((False, acl_crudo(l2[6:], 0x1)))
    return btsnoop(p)


def correr(*args):
    salida = io.StringIO()
    with contextlib.redirect_stdout(salida), contextlib.redirect_stderr(io.StringIO()):
        lc.main(list(args))
    return salida.getvalue()


class LeerCapturaTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.ruta = os.path.join(self.dir.name, "btsnoop_hci.log")
        with open(self.ruta, "wb") as f:
            f.write(captura_de_prueba())

    def tearDown(self):
        self.dir.cleanup()

    def test_nombra_las_tramas_conocidas(self):
        texto = correr(self.ruta)
        self.assertIn("sub 0B buscar reloj", texto)
        self.assertIn("6E400002-B5A3-F393-E0A9-E50E24DCCA9F RX (celular→reloj)", texto)

    def test_marca_los_subcomandos_desconocidos(self):
        texto = correr(self.ruta)
        self.assertIn("DF cat 02(ajustes) sub 30 ¿NUEVO? · 1 B datos: 03", texto)
        self.assertIn("FD cat 02 sub 30 ¿NUEVO?", texto)

    def test_arma_una_trama_partida_en_dos_escrituras(self):
        texto = correr(self.ruta)
        self.assertIn("sub 12 mensaje · 40 B datos: 00 01 02", texto)

    def test_arma_un_att_partido_en_dos_acl(self):
        self.assertEqual(correr(self.ruta).count("sub 0B buscar reloj"), 2)

    def test_agrupa_los_datos_sin_formato(self):
        texto = correr(self.ruta)
        self.assertIn("0x0022 [FF12 / FF13] ×50 = 10000 bytes", texto)

    def test_muestra_mtu_y_servicios(self):
        texto = correr(self.ruta)
        self.assertIn("MTU responde: 256", texto)
        self.assertIn("0x0020–0x0024 FF12", texto)

    def test_vuelca_los_datos_por_caracteristica(self):
        carpeta = os.path.join(self.dir.name, "salida")
        correr(self.ruta, "--volcar", carpeta)
        with open(os.path.join(carpeta, "con040_envia_h0022.bin"), "rb") as f:
            datos = f.read()
        self.assertEqual(len(datos), 10000)
        self.assertEqual(datos[:200], bytes(200))

    def test_lee_el_zip_del_informe_de_errores(self):
        zipruta = os.path.join(self.dir.name, "bugreport.zip")
        with zipfile.ZipFile(zipruta, "w") as z:
            z.write(self.ruta, "FS/data/misc/bluetooth/logs/btsnoop_hci.log")
        self.assertIn("sub 0B buscar reloj", correr(zipruta))

    def test_rechaza_lo_que_no_es_btsnoop(self):
        otro = os.path.join(self.dir.name, "otro.log")
        with open(otro, "wb") as f:
            f.write(b"hola")
        with self.assertRaises(SystemExit):
            correr(otro)


if __name__ == "__main__":
    unittest.main()
