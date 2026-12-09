'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const {scenarios, seedScenarios} = require('../src/seeders/scenarioSeed');

function fakeDatabase() {
 const stores = {};
 const table = name => {
  const rows = stores[name] = [];
  return {
   rows,
   async findOrCreate({where, defaults}) {
    const existing = rows.find(row => Object.entries(where).every(([key, value]) => row[key] === value));
    if (existing) return [existing, false];
    const row = {id:rows.length + 1, ...where, ...defaults};
    rows.push(row);
    return [row, true];
   },
   async create(values) { rows.push({id:rows.length + 1, ...values}); }
  };
 };
 const users = {
  'ADM-001':{id:1},
  'UPL-001':{id:2, agent_type:'external', rate_value_percent:5},
  'DNL-001':{id:3, agent_type:'external', rate_value_percent:10}
 };
 const tables = {
  User:{findOne:async ({where}) => users[where.agent_code]},
  Client:{findOne:async () => ({id:1, client_name:'Demo'})},
  Item:{findOne:async () => ({id:1})},
  Project:table('projects'), ProjectItem:table('items'), Invoice:table('invoices'),
  Payment:table('payments'), Commission:table('commissions')
 };
 const database = {authenticate:async () => {}, transaction:async fn => fn({})};
 return {database, tables, stores};
}

test('twenty scenarios cover invoice states and valid due dates', () => {
 const rows = scenarios('2026-12-10');
 assert.equal(rows.length, 20);
 assert.deepEqual(rows.filter(row => row.status === 'deal').reduce((counts, row) => {
  counts[row.payment] = (counts[row.payment] || 0) + 1;
  assert.ok(row.invoiceDate <= row.dueDate);
  return counts;
 }, {}), {overdue:3, upcoming:3, partial:3, paid:3});
 assert.equal(rows.filter(row => row.status === 'follow_up').length, 4);
 assert.equal(rows.filter(row => row.status === 'no_deal').length, 2);
 assert.equal(rows.filter(row => row.status === 'cancelled').length, 2);
});

test('seeding is repeatable and leaves existing demo projects unchanged', async () => {
 const {database, tables, stores} = fakeDatabase();
 const options = {database, tables, today:'2026-12-10', environment:'test'};
 await seedScenarios(options);
 const first = JSON.stringify(stores);
 await seedScenarios({...options, today:'2027-01-01'});
 assert.equal(JSON.stringify(stores), first);
 assert.equal(stores.projects.length, 20);
 assert.equal(stores.invoices.length, 12);
 assert.equal(stores.payments.length, 6);
 assert.equal(stores.commissions.length, 12);
 for (const invoice of stores.invoices) {
  const paid = stores.payments.filter(row => row.invoice_id === invoice.id)
   .reduce((sum, row) => sum + row.amount_paid, 0);
  assert.equal(invoice.status, paid === 0 ? 'unpaid' : paid === invoice.total_amount ? 'paid' : 'partial');
 }
});

test('production guard refuses before connecting', async () => {
 const {database, tables} = fakeDatabase();
 database.authenticate = () => { throw new Error('must not connect'); };
 await assert.rejects(seedScenarios({database, tables, environment:'production'}), /production/);
});
