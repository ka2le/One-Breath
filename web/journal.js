// Store local calendar dates and daily aggregates only. UTC is used for
// calendar arithmetic so a daylight-saving transition still counts as a day.
export const pad = n => String(n).padStart(2, "0");
export const today = (d = new Date()) =>
  `${d.getFullYear()}-${pad(d.getMonth()+1)}-${pad(d.getDate())}`;
const ordinal = date => Date.parse(date + "T00:00:00Z") / 86400000;
export const offset = (date, n) => new Date((ordinal(date)+n)*86400000).toISOString().slice(0,10);
export const validDate = s => typeof s === "string" && /^\d{4}-\d\d-\d\d$/.test(s)
  && Number.isFinite(ordinal(s)) && offset(s,0) === s;
export const sessions = entry => (entry?.completed || 0) + (entry?.registered || 0);
const completedDates = (days, now) => Object.keys(days).filter(d => d <= now && sessions(days[d])).sort();

export function prepareJournal(s) {
  const validNumber = (n, max) => Number.isInteger(n) && n >= 0 && n <= max;
  if (!s.days || typeof s.days !== "object" || Array.isArray(s.days)
      || Object.entries(s.days).some(([d,v]) => !validDate(d) || !v
        || !Number.isFinite(v.seconds) || v.seconds < 0
        || !validNumber(v.completed, Number.MAX_SAFE_INTEGER)
        || !validNumber(v.registered ?? 0, Number.MAX_SAFE_INTEGER))) throw Error("Invalid history.");
  s.historySince ??= Object.keys(s.days).concat(today()).sort()[0];
  s.gap ??= 3;
  s.language ??= "en";
  s.reminders ??= [];
  if (!validDate(s.historySince) || !validNumber(s.gap,30) || !s.gap
      || !["sv","en"].includes(s.language)
      || (s.undoDay && (!validDate(s.undoDay) || (!s.undoRemoved && !s.days[s.undoDay]?.registered)))
      || (s.trackingSince && !validDate(s.trackingSince))
      || !Array.isArray(s.reminders)
      || new Set(s.reminders.map(r=>r.id)).size !== s.reminders.length
      || s.reminders.some(r => typeof r.id !== "string" || !/^[\w-]{1,80}$/.test(r.id)
        || !validNumber(r.days,999) || !validNumber(r.hour,23) || !validNumber(r.minute,59)
        || typeof r.enabled !== "boolean" || !Array.isArray(r.weekdays) || !r.weekdays.length
        || new Set(r.weekdays).size !== r.weekdays.length
        || r.weekdays.some(n => !validNumber(n,7) || !n)
        || (r.considered && !validDate(r.considered)))) throw Error("Invalid saved meditation data.");
}

export function register(s, date, now = today()) {
  if (!validDate(date) || date > now) throw Error("Invalid date.");
  const day = s.days[date] ??= {seconds: 0, completed: 0};
  day.registered = (day.registered || 0) + 1;
  delete s.undoRemoved;
  s.undoDay = date;
}
export function removeRegistration(s, date) {
  const day = s.days[date];
  if (!day?.registered) return;
  day.registered--;
  if (!sessions(day) && !day.seconds) delete s.days[date];
  s.undoDay = date;
  s.undoRemoved = true;
}
export function undo(s) {
  if (!s.undoDay) return;
  if (s.undoRemoved) register(s,s.undoDay,s.undoDay);
  else removeRegistration(s,s.undoDay);
  delete s.undoDay;
  delete s.undoRemoved;
}
export function stats(s, now = today()) {
  let prev, current = 0, longest = 0, total = 0, seconds = 0;
  for (const date of completedDates(s.days, now)) {
    current = prev && ordinal(date) - ordinal(prev) <= s.gap ? current + 1 : 1;
    longest = Math.max(longest, current);
    prev = date;
  }
  if (prev && ordinal(now) - ordinal(prev) > s.gap) current = 0;
  for (const [date, day] of Object.entries(s.days)) {
    if (date > now) continue;
    total += sessions(day);
    seconds += day.seconds;
  }
  return {current, longest, total, seconds};
}
export function period(s, selected, count, now = today()) {
  const age = Math.max(0, ordinal(now)-ordinal(selected));
  const end = offset(now, -Math.floor(age/count)*count);
  const dates = Array.from({length:count}, (_,i) => offset(end,i+1-count));
  function value(date) {
    return s.days[date]?.seconds ?? (date >= s.historySince ? 0 : null);
  }
  const values = dates.map(value);
  const previous = dates.map(date => value(offset(date,-count)));
  const sum = list => list.reduce((a,b)=>a+b,0);
  const before = sum(previous), total = sum(values);
  const delta = !before || previous.includes(null) || values.includes(null) ? null
    : Math.round((total-before)*100/before);
  return {end,dates,values,delta,total:values.every(x=>x===null) ? null : total};
}
export function newReminder() {
  return {id:crypto.randomUUID(), days:0, hour:20, minute:0, weekdays:[1,2,3,4,5,6,7], enabled:true};
}
// Only a running page considers this minute. Do not replay missed dates or
// emit twice across DST overlap, reloads, or changes to the same rule.
export function due(s, date = new Date()) {
  const key = today(date);
  const match = s.reminders.filter(r => r.enabled && r.considered !== key
    && r.weekdays.includes(date.getDay() || 7)
    && date.getHours() === r.hour && date.getMinutes() === r.minute);
  if (!match.length) return [];
  const last = completedDates(s.days, key).at(-1);
  const days = ordinal(key) - ordinal(last || s.trackingSince || key);
  return match.filter(r => last !== key && days >= r.days).map(rule=>({rule,days,last}));
}
