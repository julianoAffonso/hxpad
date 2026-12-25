#!/usr/bin/env python3
"""What catalog.py makes of a parameter record: python3 -I tools/catalog_test.py (no firmware image needed)."""
import pathlib
import struct
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import catalog  # noqa: E402


def bits(n):
    """A whole number as the record keeps it: its bits in a float."""
    return struct.unpack('<f', struct.pack('<i', n))[0]


def record(name, kind, lo=0, hi=0, default=0, display='', short='', meta=None):
    conv = bits if kind in (1, 2) else float
    return dict(name=name, type=kind, slot=0, min=conv(lo), max=conv(hi), default=conv(default), displayName=display,
                displayNameShort=short, meta=meta or {})


class Names(unittest.TestCase):
    def test_display_name_first(self):
        self.assertEqual('Low Freq', catalog.knob_name(record('LowFreq', 3, display='Low Freq', short='LoFreq')))

    def test_key_when_nothing_else(self):
        self.assertEqual('Grit', catalog.knob_name(record('Grit', 3)))

    def test_short_name_that_is_the_key_with_its_spaces(self):
        # as hxtra's fx_block.param writes a knob of several words
        self.assertEqual('Octave -1', catalog.knob_name(record('Octave-1', 3, short='Octave -1')))

    def test_stock_short_name_is_an_abbreviation_and_stays_out(self):
        self.assertEqual('Position', catalog.knob_name(record('Position', 3, short='Psition')))
        self.assertEqual('SlowSpeed', catalog.knob_name(record('SlowSpeed', 3, short='Slow')))
        # a stock key with a space, its short name without: the key reads better
        self.assertEqual('BBD Size', catalog.knob_name(record('BBD Size', 3, short='BBDSize')))


class Labels(unittest.TestCase):
    def test_a_list(self):
        k = catalog.knob(record('FuzzType', 2, 0, 1, display='Fuzz Type', meta={'displayType': 'List', '0': 'Fuzz 1', '1': 'Fuzz 2', 'displayNameShort': 'FzType'}))
        self.assertEqual({'0': 'Fuzz 1', '1': 'Fuzz 2'}, k['labels'])
        self.assertEqual(('Fuzz Type', 'int', 0, 1), (k['name'], k['type'], k['min'], k['max']))

    def test_only_the_values_the_knob_takes(self):
        meta = {'displayType': 'list', '0': 'Off', '1': '1/4"', '2': 'Send', '3': 'Both', '1_short': 'x'}
        self.assertEqual({'1': '1/4"', '2': 'Send', '3': 'Both'}, catalog.knob(record('applyEQ', 2, 1, 3, meta=meta))['labels'])

    def test_values_below_zero(self):
        meta = {'-1': 'Down', '0': 'None', '1': 'Up'}
        self.assertEqual({'-1': 'Down', '0': 'None', '1': 'Up'}, catalog.knob(record('Dir', 2, -1, 1, meta=meta))['labels'])

    def test_an_on_off_with_names(self):
        k = catalog.knob(record('Speed', 1, meta={'displayType': 'list', 'false': 'Slow', 'true': 'Fast'}))
        self.assertEqual({'0': 'Slow', '1': 'Fast'}, k['labels'])
        self.assertEqual((0, 1), (k['min'], k['max']))

    def test_none_where_the_record_has_none(self):
        self.assertNotIn('labels', catalog.knob(record('Drive', 3, 0.0, 1.0, 0.5, meta={'displayType': 'knob'})))
        self.assertNotIn('labels', catalog.knob(record('Voices', 2, 1, 4, 2)))
        self.assertNotIn('labels', catalog.knob(record('Cut', 1, meta={'0': 'off'})))   # an on/off is named by false and true


def model(symbol, *knobs, cost=10):
    return dict(symbol=symbol, name=symbol, category='distortion', cost=cost, knobs=[dict(id=k) for k in knobs])


class Merge(unittest.TestCase):
    """One catalog from several images: no one build holds every feature."""

    def test_knobs_after_the_models_own_or_before_a_hidden_last_one(self):
        self.assertEqual(2, catalog.placed(['Gain', 'Tone'], ['Gain', 'Tone', 'Mix']))
        self.assertEqual(2, catalog.placed(['Gain', 'Tone', 'Smart'], ['Gain', 'Tone', 'Frequency', 'Mix', 'Smart']))
        self.assertIsNone(catalog.placed(['Gain', 'Tone', 'Smart'], ['Gain', 'Mix', 'Tone', 'Smart']))
        self.assertIsNone(catalog.placed(['Gain', 'Tone'], ['Gain']))

    def test_what_another_image_has_more_is_taken(self):
        first = {1: model('A', 'Gain'), 2: model('B', 'Gain', 'Sidechain', cost=7), 555: model('HD2_DistNAMLite', 'Input'), 383: model('Bassist', 'Voice')}
        more = {1: model('A', 'Gain', 'Mix', cost=99), 2: model('B', 'Gain'), 555: model('HD2_DistXenomorphFuzzMono', 'Fuzz'), 181: model('Metronome', 'Level')}
        got = catalog.merge(first, more)
        self.assertEqual(['Gain', 'Mix'], [k['id'] for k in got[1]['knobs']])
        self.assertEqual(10, got[1]['cost'], 'the cost stays the first image\'s')
        self.assertEqual(['Gain', 'Sidechain'], [k['id'] for k in got[2]['knobs']], 'a model the later image has less of stays')
        self.assertEqual('HD2_DistNAMLite', got[555]['symbol'], 'the capture player keeps the number it takes')
        self.assertEqual({1, 2, 181, 383, 555}, set(got))

    def test_images_that_disagree_are_refused(self):
        with self.assertRaises(SystemExit):
            catalog.merge({1: model('A', 'Gain', 'Tone')}, {1: model('A', 'Gain', 'Mix')})
        with self.assertRaises(SystemExit):
            catalog.merge({1: model('A', 'Gain')}, {1: model('Z', 'Gain')})


if __name__ == '__main__':
    unittest.main()
