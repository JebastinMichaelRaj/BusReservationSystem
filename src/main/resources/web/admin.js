'use strict';

/* Admin dashboard. Credentials live only in this variable and vanish on reload. */
let adminAuth = null;
let adminTab = 'dashboard';
let scheduleFrom = null;
const adminApi = (path, options = {}) => api(`/api/admin/${path}`, { ...options, auth: adminAuth });
const content = $('#admin-content');

$('#login-form').addEventListener('submit', guard(async event => {
  event.preventDefault();
  const form = event.target;
  const bytes = new TextEncoder().encode(`${form.username.value}:${form.password.value}`);
  adminAuth = `Basic ${btoa(String.fromCharCode(...bytes))}`;
  await adminApi('dashboard');
  form.reset();
  form.hidden = true;
  $('#admin-area').hidden = false;
  await showTab('dashboard');
}));

$('#logout').addEventListener('click', () => {
  adminAuth = null;
  content.replaceChildren();
  $('#admin-area').hidden = true;
  $('#login-form').hidden = false;
});

document.querySelectorAll('[data-tab]').forEach(button =>
  button.addEventListener('click', guard(() => showTab(button.dataset.tab))));

async function showTab(tab) {
  adminTab = tab;
  document.querySelectorAll('[data-tab]').forEach(b => b.classList.toggle('active', b.dataset.tab === tab));
  const views = { dashboard: dashboardView, schedules: schedulesView, buses: busesView, routes: routesView };
  await views[tab]();
}

const field = (label, control) => el('label', {}, label, control);
const input = (name, type = 'text', extra = {}) => el('input', { name, type, required: true, ...extra });
const select = (name, options) => el('select', { name, required: true },
  options.map(([value, text]) => el('option', { value }, text)));

function adminForm(title, controls, submit) {
  const form = el('form', { className: 'card' }, el('h3', {}, title),
    el('div', { className: 'row' }, controls, el('button', { type: 'submit', className: 'primary' }, 'Save')));
  form.addEventListener('submit', guard(async event => {
    event.preventDefault();
    await submit(Object.fromEntries(new FormData(form)));
    toast('Saved');
    await showTab(adminTab);
  }));
  return form;
}

async function dashboardView() {
  const data = await adminApi('dashboard');
  const t = data.totals;
  const stat = (label, value) => el('div', { className: 'card' }, label, el('strong', {}, value));
  content.replaceChildren(
    el('div', { className: 'stats' },
      stat('Net revenue', money(t.netRevenue)), stat('Gross sales', money(t.grossSales)),
      stat('Refunds', money(t.refunds)), stat('Bookings', String(t.totalBookings)),
      stat('Seats held', String(t.activeSeats)), stat('Upcoming trips', String(t.upcomingTrips))),
    el('div', { className: 'card' }, el('h3', {}, 'Occupancy, next 7 days'),
      table(['Route', 'Trips', 'Seats booked', 'Occupancy'], data.occupancyNext7Days.map(o => {
        const pct = o.capacity ? (100 * o.booked / o.capacity) : 0;
        return [o.route, String(o.trips), `${o.booked} / ${o.capacity}`,
          el('span', {}, el('meter', { min: 0, max: 100, value: pct }), ` ${pct.toFixed(1)}%`)];
      }))),
    el('div', { className: 'card' }, el('h3', {}, 'Recent bookings'),
      table(['Ticket', 'Contact', 'Seats', 'Paid', 'Refunded', 'Status'], data.recentBookings.map(b => [
        b.ticketId, b.contactName, b.seats.map(s => s.seatNo).join(', '),
        money(b.totalAmount), money(b.refundAmount), b.status.replace('_', ' ')]))));
}

async function busesView() {
  const buses = await adminApi('buses');
  content.replaceChildren(
    adminForm('Add bus', [
      field('Registration no.', input('registrationNo')),
      field('Name', input('name')),
      field('Type', select('type', ['SEATER', 'AC_SEATER', 'SLEEPER', 'AC_SLEEPER'].map(v => [v, typeName(v)]))),
      field('Seats', input('totalSeats', 'number', { min: 10, max: 60 })),
    ], v => adminApi('buses', { method: 'POST', body: { ...v, totalSeats: Number(v.totalSeats) } })),
    el('div', { className: 'card' }, table(['Registration', 'Name', 'Type', 'Seats', 'State', ''],
      buses.map(b => [b.registrationNo, b.name, typeName(b.type), String(b.totalSeats),
        b.active ? 'Active' : 'Inactive',
        el('button', { type: 'button', onclick: guard(async () => {
          await adminApi(`buses/${b.id}/active`, { method: 'PUT', body: { active: !b.active } });
          await showTab('buses');
        }) }, b.active ? 'Deactivate' : 'Activate')]))));
}

async function routesView() {
  const routes = await adminApi('routes');
  content.replaceChildren(
    adminForm('Add route', [
      field('From', input('source')), field('To', input('destination')),
      field('Distance (km)', input('distanceKm', 'number', { min: 1 })),
      field('Duration (minutes)', input('durationMinutes', 'number', { min: 10 })),
    ], async v => {
      await adminApi('routes', { method: 'POST', body: { ...v,
        distanceKm: Number(v.distanceKm), durationMinutes: Number(v.durationMinutes) } });
      await init();   // refresh the passenger city lists
    }),
    el('div', { className: 'card' }, table(['From', 'To', 'Distance', 'Duration', ''],
      routes.map(r => [r.source, r.destination, `${r.distanceKm} km`, `${r.durationMinutes} min`,
        el('button', { type: 'button', className: 'danger', onclick: guard(async () => {
          if (!window.confirm(`Delete route ${r.source} → ${r.destination}?`)) return;
          await adminApi(`routes/${r.id}`, { method: 'DELETE' });
          await init();
          await showTab('routes');
        }) }, 'Delete')]))));
}

async function schedulesView() {
  scheduleFrom = scheduleFrom || settings.today;
  const [buses, routes, trips] = await Promise.all(
    [adminApi('buses'), adminApi('routes'), adminApi(`schedules?from=${scheduleFrom}`)]);

  const form = adminForm('Add departure', [
    field('Bus', select('busId', buses.filter(b => b.active).map(b => [b.id, `${b.name} (${b.registrationNo})`]))),
    field('Route', select('routeId', routes.map(r => [r.id, `${r.source} → ${r.destination}`]))),
    field('Departure', input('departureTime', 'datetime-local')),
    field('Arrival (optional)', input('arrivalTime', 'datetime-local', { required: false })),
    field('Fare', input('fare', 'number', { min: 1, step: '0.01' })),
  ], v => adminApi('schedules', { method: 'POST', body: {
    busId: Number(v.busId), routeId: Number(v.routeId), departureTime: v.departureTime,
    arrivalTime: v.arrivalTime || null, fare: Number(v.fare) } }));

  const fromInput = el('input', { type: 'date', value: scheduleFrom, onchange: guard(async e => {
    scheduleFrom = e.target.value || settings.today;
    await showTab('schedules');
  }) });
  const manifest = el('div');

  const editTrip = guard(async t => {
    const fare = window.prompt(`New fare for trip #${t.id}`, t.fare);
    if (fare === null) return;
    // Times can only move while the trip has no bookings; the server enforces this.
    const departure = t.bookedSeats ? t.departureTime
      : window.prompt('Departure (YYYY-MM-DDTHH:MM)', t.departureTime.slice(0, 16));
    if (departure === null) return;
    const unmoved = departure.slice(0, 16) === t.departureTime.slice(0, 16);
    await adminApi(`schedules/${t.id}`, { method: 'PUT', body: { busId: t.busId, routeId: t.routeId,
      departureTime: unmoved ? t.departureTime : departure,
      arrivalTime: unmoved ? t.arrivalTime : null, fare: Number(fare) } });
    toast('Trip updated');
    await showTab('schedules');
  });
  const cancelTrip = guard(async t => {
    if (!window.confirm(`Cancel trip #${t.id}? All passengers get a 100% refund.`)) return;
    const result = await adminApi(`schedules/${t.id}/cancel`, { method: 'POST', body: {} });
    toast(`${result.bookingsCancelled} booking(s) cancelled, ${money(result.totalRefunded)} refunded`);
    await showTab('schedules');
  });
  const showManifest = guard(async t => {
    const data = await adminApi(`schedules/${t.id}/manifest`);
    const rows = data.bookings.flatMap(b => b.seats.filter(s => s.status === 'BOOKED').map(s =>
      [String(s.seatNo), s.passengerName, String(s.age), s.gender, b.phone, b.ticketId]));
    rows.sort((a, b) => Number(a[0]) - Number(b[0]));
    manifest.replaceChildren(el('div', { className: 'card' },
      el('h3', {}, `Passenger manifest, trip #${t.id}: ${t.source} → ${t.destination}, ${when(t.departureTime)}`),
      rows.length ? table(['Seat', 'Passenger', 'Age', 'Gender', 'Phone', 'Ticket'], rows) : 'No passengers yet.'));
    manifest.scrollIntoView({ behavior: 'smooth' });
  });
  const action = (label, handler, t, className = '') =>
    el('button', { type: 'button', className, onclick: () => handler(t) }, label);

  content.replaceChildren(form, el('div', { className: 'card' },
    field('Show 7 days from', fromInput),
    table(['#', 'Departure', 'Route', 'Bus', 'Fare', 'Booked', 'Status', ''], trips.map(t => [
      String(t.id), when(t.departureTime), `${t.source} → ${t.destination}`, t.busName, money(t.fare),
      `${t.bookedSeats} / ${t.totalSeats}`, t.status,
      el('div', { className: 'actions' }, action('Manifest', showManifest, t),
        t.status === 'SCHEDULED' && action('Edit', editTrip, t),
        t.status === 'SCHEDULED' && action('Cancel', cancelTrip, t, 'danger')),
    ]))), manifest);
}
