'use strict';

/* ---------- helpers shared with admin.js ---------- */
const $ = (selector, root = document) => root.querySelector(selector);

/** Builds a DOM element. Text is always inserted as text, never parsed as HTML. */
function el(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(props)) {
    if (key.startsWith('on')) node.addEventListener(key.slice(2), value);
    else if (key in node) node[key] = value;
    else node.setAttribute(key, value);
  }
  for (const child of children.flat()) {
    if (child !== null && child !== undefined && child !== false) node.append(child);
  }
  return node;
}

async function api(path, { method = 'GET', body, auth } = {}) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (auth) headers.Authorization = auth;
  let response;
  try {
    response = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  } catch (e) {
    throw new Error('Cannot reach the server');
  }
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(data.error || `Request failed (${response.status})`);
  return data;
}

let toastTimer;
function toast(message, isError = false) {
  const box = $('#toast');
  box.textContent = message;
  box.className = isError ? 'error' : '';
  box.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { box.hidden = true; }, 6000);
}

/** Wraps an async action so that any error is shown to the user. */
const guard = fn => async (...args) => {
  try { await fn(...args); } catch (e) { toast(e.message, true); }
};

let settings = { currency: '', maxSeats: 6, taxPercent: 0, today: '' };
const money = value => `${settings.currency} ${Number(value).toFixed(2)}`;
const when = iso => new Date(iso).toLocaleString('en-GB',
  { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit' });
const typeName = type => type.replace('_', ' ');

function table(headings, rows) {
  return el('div', { className: 'table-wrap' }, el('table', {},
    el('thead', {}, el('tr', {}, headings.map(h => el('th', {}, h)))),
    el('tbody', {}, rows.map(cells => el('tr', {}, cells.map(c => el('td', {}, c)))))));
}

/* ---------- navigation ---------- */
document.querySelectorAll('.main-nav button').forEach(button => button.addEventListener('click', () => {
  document.querySelectorAll('.main-nav button').forEach(b => b.classList.toggle('active', b === button));
  for (const name of ['search', 'manage', 'admin']) $(`#view-${name}`).hidden = name !== button.dataset.view;
}));

/* ---------- search ---------- */
const searchForm = $('#search-form');
const noSeatsHint = () => el('p', { className: 'muted' }, 'Select seats to enter passenger details.');
let trips = [];
let current = null;          // { trip, bookedSeats }
let selected = new Map();    // seatNo -> passenger fieldset
let pollTimer = null;

async function init() {
  settings = await api('/api/config');
  const cities = await api('/api/cities');
  for (const name of ['from', 'to']) {
    searchForm[name].replaceChildren(el('option', { value: '' }, 'Choose city'),
      ...cities.map(city => el('option', { value: city }, city)));
  }
  const tomorrow = new Date(`${settings.today}T00:00:00Z`);
  tomorrow.setUTCDate(tomorrow.getUTCDate() + 1);
  searchForm.date.min = settings.today;
  searchForm.date.value = tomorrow.toISOString().slice(0, 10);
}

$('#swap').addEventListener('click', () => {
  [searchForm.from.value, searchForm.to.value] = [searchForm.to.value, searchForm.from.value];
});

searchForm.addEventListener('submit', guard(async event => {
  event.preventDefault();
  closeBookingPanel();
  $('#confirmation').replaceChildren();
  const query = new URLSearchParams(new FormData(searchForm));
  trips = await api(`/api/trips?${query}`);
  $('#filters').hidden = trips.length === 0;
  renderTrips();
}));

$('#filter-type').addEventListener('change', renderTrips);
$('#sort').addEventListener('change', renderTrips);

function renderTrips() {
  const type = $('#filter-type').value;
  const sorters = {
    time: (a, b) => a.departureTime.localeCompare(b.departureTime),
    price: (a, b) => a.fare - b.fare,
    seats: (a, b) => b.availableSeats - a.availableSeats,
  };
  const shown = trips.filter(t => !type || t.busType === type).sort(sorters[$('#sort').value]);
  $('#results').replaceChildren(...(shown.length ? shown.map(t => el('div', { className: 'card trip' },
    el('div', {}, el('strong', {}, t.busName), ' ', el('span', { className: 'muted' }, typeName(t.busType)),
      el('div', {}, `${when(t.departureTime)} → ${when(t.arrivalTime)}`)),
    el('div', {}, el('div', { className: 'total' }, money(t.fare)),
      el('div', { className: 'muted' }, t.availableSeats ? `${t.availableSeats} seats left` : 'Sold out')),
    el('button', { type: 'button', className: 'primary', disabled: !t.availableSeats,
      onclick: guard(() => openTrip(t.id)) }, 'Select seats'),
  )) : [el('p', { className: 'card' }, 'No buses match. Try another date or filter.')]));
}

/* ---------- seat map and booking ---------- */
function closeBookingPanel() {
  clearInterval(pollTimer);
  current = null;
  selected = new Map();
  $('#booking-panel').hidden = true;
  $('#passengers').replaceChildren(noSeatsHint());
}

async function openTrip(id) {
  closeBookingPanel();
  $('#confirmation').replaceChildren();
  current = await api(`/api/trips/${id}`);
  const t = current.trip;
  $('#trip-title').textContent = `${t.source} → ${t.destination} | ${t.busName} | ${when(t.departureTime)}`;
  $('#booking-panel').hidden = false;
  renderSeats();
  renderFare();
  $('#booking-panel').scrollIntoView({ behavior: 'smooth' });
  clearInterval(pollTimer);
  pollTimer = setInterval(() => refreshSeats(id).catch(() => {}), 4000);
}

async function refreshSeats(id) {
  const latest = await api(`/api/trips/${id}`);
  if (!current || current.trip.id !== id) return;
  current = latest;
  const lost = [...selected.keys()].filter(seat => latest.bookedSeats.includes(seat));
  lost.forEach(removeSeat);
  if (lost.length) toast(`Seat ${lost.join(', ')} was just booked by someone else`, true);
  renderSeats();
  renderFare();
}

function renderSeats() {
  const { trip, bookedSeats } = current;
  const sleeper = trip.busType.includes('SLEEPER');
  const perRow = sleeper ? 3 : 4;             // 2+1 berths or 2+2 seats
  const map = $('#seat-map');
  const focused = document.activeElement?.dataset?.seat;
  map.className = sleeper ? 'sleeper' : '';
  map.style.gridTemplateColumns = `repeat(2, 42px) 22px repeat(${perRow - 2}, 42px)`;
  const cells = [];
  for (let seat = 1; seat <= trip.totalSeats; seat++) {
    if ((seat - 1) % perRow === 2) cells.push(el('span'));   // aisle
    const taken = bookedSeats.includes(seat);
    const chosen = selected.has(seat);
    cells.push(el('button', {
      type: 'button', disabled: taken, 'data-seat': seat,
      className: `seat${taken ? ' taken' : ''}${chosen ? ' chosen' : ''}`,
      'aria-pressed': String(chosen), 'aria-label': `Seat ${seat}${taken ? ' booked' : ''}`,
      onclick: () => toggleSeat(seat),
    }, String(seat)));
  }
  map.replaceChildren(...cells);
  if (focused) $(`[data-seat="${focused}"]`, map)?.focus();
}

function toggleSeat(seat) {
  if (selected.has(seat)) {
    removeSeat(seat);
  } else {
    if (selected.size >= settings.maxSeats) {
      toast(`You can book up to ${settings.maxSeats} seats`, true);
      return;
    }
    if (!selected.size) $('#passengers').replaceChildren();
    const fields = el('fieldset', {}, el('legend', {}, `Passenger in seat ${seat}`),
      el('label', {}, 'Full name', el('input', { name: 'name', required: true, maxLength: 60 })),
      el('label', {}, 'Age', el('input', { name: 'age', type: 'number', min: 1, max: 120, required: true })),
      el('label', {}, 'Gender', el('select', { name: 'gender', required: true },
        ['', 'FEMALE', 'MALE', 'OTHER'].map(g => el('option', { value: g }, g || 'Choose')))));
    selected.set(seat, fields);
    $('#passengers').append(fields);
  }
  renderSeats();
  renderFare();
}

function removeSeat(seat) {
  selected.get(seat)?.remove();
  selected.delete(seat);
  if (!selected.size) $('#passengers').replaceChildren(noSeatsHint());
}

function renderFare() {
  const base = Number(current.trip.fare);
  // Same per-seat rounding as the server (half up to 2 decimals).
  const tax = Math.round(base * settings.taxPercent + 1e-6) / 100;
  $('#fare-summary').textContent = selected.size
    ? `${selected.size} seat(s): ${money((base + tax) * selected.size)} incl. ${settings.taxPercent}% tax`
    : `${money(base)} per seat + ${settings.taxPercent}% tax`;
}

$('#booking-form').addEventListener('submit', guard(async event => {
  event.preventDefault();
  if (!selected.size) throw new Error('Select at least one seat');
  const form = event.target;
  const button = $('button[type=submit]', form);
  const passengers = [...selected].map(([seatNo, fields]) => ({
    seatNo,
    name: $('[name=name]', fields).value,
    age: Number($('[name=age]', fields).value),
    gender: $('[name=gender]', fields).value,
  }));
  button.disabled = true;
  try {
    const details = await api('/api/bookings', { method: 'POST', body: {
      scheduleId: current.trip.id,
      contactName: form.contactName.value,
      email: form.email.value,
      phone: form.phone.value,
      passengers,
    } });
    closeBookingPanel();
    form.reset();
    $('#results').replaceChildren();
    $('#filters').hidden = true;
    toast(`Booking confirmed: ${details.booking.ticketId}`);
    await showTicket(details.booking.ticketId, details.booking.email, $('#confirmation'));
  } catch (error) {
    if (current) await refreshSeats(current.trip.id);
    throw error;
  } finally {
    button.disabled = false;
  }
}));

/* ---------- tickets, history and cancellation ---------- */
async function showTicket(ticketId, email, target) {
  const base = `/api/bookings/${encodeURIComponent(ticketId)}`;
  const query = `email=${encodeURIComponent(email)}`;
  const { booking, trip } = await api(`${base}?${query}`);
  const response = await fetch(`${base}/ticket.txt?${query}`);
  if (!response.ok) throw new Error('Could not load the ticket');
  const text = await response.text();
  const card = el('div', { className: 'card' },
    el('h2', {}, `Ticket ${booking.ticketId}`),
    el('pre', { className: 'ticket' }, text),
    el('div', { className: 'actions' },
      el('button', { type: 'button', onclick: () => window.print() }, 'Print'),
      el('a', { href: `${base}/ticket.pdf?${query}` }, 'Download PDF'),
      el('a', { href: `${base}/ticket.txt?${query}` }, 'Download text')));

  const live = booking.seats.filter(s => s.status === 'BOOKED');
  if (live.length && trip.status === 'SCHEDULED') {
    const boxes = live.map(s => el('input', { type: 'checkbox', value: s.seatNo, checked: true }));
    card.append(el('div', { className: 'actions' }, el('strong', {}, 'Cancel seats:'),
      live.map((s, i) => el('span', {}, boxes[i], ` ${s.seatNo} (${s.passengerName})`)),
      el('button', { type: 'button', className: 'danger', onclick: guard(async () => {
        const seats = boxes.filter(b => b.checked).map(b => Number(b.value));
        if (!seats.length) throw new Error('Tick at least one seat to cancel');
        const quote = await api(`${base}/refund-quote?${query}&seats=${seats.join(',')}`);
        const ok = window.confirm(`Cancel seat(s) ${seats.join(', ')}?\n`
          + `Refund ${quote.refundPercent}%: ${money(quote.refundAmount)}\n`
          + `Cancellation charge: ${money(quote.cancellationCharge)}`);
        if (!ok) return;
        const done = await api(`${base}/cancel`, { method: 'POST', body: { email, seats } });
        toast(`Cancelled. Refund due: ${money(done.refundAmount)} (${done.refundPercent}%)`);
        await showTicket(ticketId, email, target);
      }) }, 'Cancel and see refund')));
  }
  target.replaceChildren(card);
}

$('#ticket-form').addEventListener('submit', guard(async event => {
  event.preventDefault();
  $('#ticket-view').replaceChildren();
  await showTicket(event.target.ticketId.value.trim(), event.target.email.value.trim(), $('#ticket-view'));
}));

$('#history-form').addEventListener('submit', guard(async event => {
  event.preventDefault();
  const form = event.target;
  $('#ticket-view').replaceChildren();
  const list = await api('/api/my-bookings', { method: 'POST',
    body: { email: form.email.value, phone: form.phone.value } });
  $('#history').replaceChildren(el('div', { className: 'card' }, list.length
    ? table(['Ticket', 'Journey', 'Departure', 'Status', ''], list.map(({ booking, trip }) => [
      booking.ticketId, `${trip.source} → ${trip.destination}`, when(trip.departureTime),
      booking.status.replace('_', ' '),
      el('button', { type: 'button',
        onclick: guard(() => showTicket(booking.ticketId, booking.email, $('#ticket-view'))) }, 'Open'),
    ]))
    : 'No bookings found for that email and phone.'));
}));

$('#passengers').replaceChildren(noSeatsHint());
guard(init)();
