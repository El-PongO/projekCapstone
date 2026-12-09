'use strict';

const formatter = new Intl.NumberFormat('id-ID', {
 minimumFractionDigits: 2,
 maximumFractionDigits: 2
});

function formatRupiah(value) {
 const number = Number(value);
 if (!Number.isFinite(number)) throw new TypeError('Nominal tidak valid');
 return `Rp ${formatter.format(number)}`;
}

module.exports = {formatRupiah};
