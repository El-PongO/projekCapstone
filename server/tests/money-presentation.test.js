'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const {formatRupiah} = require('../src/services/moneyPresentation');

test('formats large and fractional amounts with Indonesian separators', () => {
 assert.equal(formatRupiah('123456789012.50'), 'Rp 123.456.789.012,50');
 assert.equal(formatRupiah(100000), 'Rp 100.000,00');
 assert.throws(() => formatRupiah('not a number'), TypeError);
});
