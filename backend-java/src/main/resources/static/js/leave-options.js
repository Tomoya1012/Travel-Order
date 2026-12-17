(() => {
  'use strict';
  const type = document.getElementById('leaveTypeId');
  const detail = document.getElementById('detailKind');
  const start = document.getElementById('startDate');
  const end = document.getElementById('endDate');
  const period = document.getElementById('verifiedPeriod');
  const partial = document.getElementById('partialDate');
  const iso = date => date.toISOString().slice(0, 10);
  function options() {
    const code = type.selectedOptions[0]?.dataset.code;
    for (const option of detail.options) {
      option.hidden = option.disabled = !!option.value && option.dataset.code !== code;
      if (option.disabled && option.selected) detail.value = '';
    }
    for (const [id, applies] of [['location', code === 'VL'], ['illness', code === 'SL']]) {
      const field = document.getElementById(id);
      field.disabled = !applies;
      field.closest('.mb-3').hidden = !applies;
    }
    for (const item of document.querySelectorAll('[data-documents-for]')) item.hidden = item.dataset.documentsFor !== type.value;
  }
  function dates() {
    const window = period.selectedOptions[0]?.dataset;
    if (!window) return;
    const opening = type.selectedOptions[0]?.dataset.opening;
    start.min = opening && opening > window.from ? opening : window.from;
    start.max = window.through;
    end.min = start.value || start.min;
    const latest = start.value ? new Date(start.value + 'T00:00:00Z') : null;
    if (latest) latest.setUTCDate(latest.getUTCDate() + 28);
    end.max = latest && iso(latest) < window.through ? iso(latest) : window.through;
    partial.min = start.value || window.from;
    partial.max = end.value || end.max;
  }
  // Preserve the verified window of an existing draft rather than silently switching periods.
  for (const option of period.options) if (start.value && start.value >= option.dataset.from && (end.value || start.value) <= option.dataset.through) {option.selected = true; break;}
  type.addEventListener('change', () => {options(); dates();});
  for (const field of [start, end, period]) field.addEventListener('change', dates);
  options(); dates();
})();
