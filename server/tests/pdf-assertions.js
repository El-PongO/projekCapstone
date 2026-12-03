'use strict';

const assert = require('node:assert/strict');
const zlib = require('node:zlib');

function pageContents(pdf) {
  const raw = pdf.toString('latin1');
  const pageCount = (raw.match(/\/Type\s*\/Page\b/g) || []).length;
  const pages = [];
  for (const match of raw.matchAll(/stream\r?\n/g)) {
    const end = raw.indexOf('endstream', match.index + match[0].length);
    if (end < 0) continue;
    try {
      const stream = zlib.inflateSync(pdf.subarray(match.index + match[0].length, end)).toString('latin1');
      if (/\bBT\b/.test(stream)) pages.push(stream);
    } catch (error) {
      if (error.code !== 'Z_DATA_ERROR') throw error;
    }
  }
  assert.equal(pages.length, pageCount);
  return pages;
}

function pageText(page) {
  return [...page.matchAll(/<([0-9a-f]+)>/gi)]
    .map(match => Buffer.from(match[1], 'hex').toString('latin1')).join('');
}

function assertLetterheadOnEveryPage(pdf) {
  const pages = pageContents(pdf);
  for (const page of pages) {
    const text = pageText(page);
    assert.ok(text.includes('INTEGRA AGENCY'));
    assert.ok(text.includes('Jl. Ngagel Jaya Tengah No.73-77, Baratajaya,'));
    assert.ok(text.includes('Kec. Gubeng, Surabaya, Jawa Timur 60284'));
    assert.match(page, /\/I\d+ Do/);
    assert.match(page, /\d+(?:\.\d+)? \d+(?:\.\d+)? m\n\d+(?:\.\d+)? \d+(?:\.\d+)? l\n1 w/);
  }
  return pages.length;
}

module.exports = {assertLetterheadOnEveryPage, pageContents, pageText};
