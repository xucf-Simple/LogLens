import asyncio
import pathlib
import tempfile
import types
import unittest
from unittest import mock

from engine import Engine, validate_config


class ThrottlePrecisionTests(unittest.IsolatedAsyncioTestCase):
    async def test_fractional_effective_bandwidth_reaches_pacer_without_truncation(self):
        config = validate_config({'throttle': {
            'enabled': True, 'download': 40.32, 'upload': 23.52,
            'host': 'example.test', 'client': '*', 'shared': False,
        }})
        self.assertEqual(config['throttle']['download'], 40.32)
        self.assertEqual(config['throttle']['upload'], 23.52)

        class Writer:
            def __init__(self):
                self.content = bytearray()

            def write(self, data):
                self.content.extend(data)

            async def drain(self):
                pass

        delays = []

        async def elapsed(awaitable, timeout):
            awaitable.close()
            delays.append(timeout)
            raise asyncio.TimeoutError()

        with tempfile.TemporaryDirectory() as folder:
            engine = Engine(pathlib.Path(folder), lambda *args, **kwargs: None)
            engine.config = config
            for direction, rate in [('download', 40.32), ('upload', 23.52)]:
                writer = Writer()
                with mock.patch('engine.time', types.SimpleNamespace(monotonic=lambda: 100.0)), \
                        mock.patch('engine.asyncio.wait_for', side_effect=elapsed):
                    await engine.pace(b'x' * 100, writer, 'https://example.test/a', '192.0.2.30', direction, 'fixture')
                self.assertEqual(writer.content, b'x' * 100)
                self.assertAlmostEqual(delays[-1], 100 / (rate * 1000 / 8), places=8)


if __name__ == '__main__':
    unittest.main()
