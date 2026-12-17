const preview = document.querySelector('.preview');
const steps = [...document.querySelectorAll('.steps article')];

function showCurrentStep() {
  const stacked = preview.offsetWidth === preview.parentElement.offsetWidth;
  const target = (window.innerHeight + (stacked ? preview.offsetHeight : 0)) / 2;
  const next = steps.findIndex(step => step.getBoundingClientRect().bottom > target);
  const current = String(next === -1 ? steps.length - 1 : next);
  if (preview.dataset.step !== current) preview.dataset.step = current;
}

window.addEventListener('scroll', showCurrentStep, { passive: true });
window.addEventListener('resize', showCurrentStep);
showCurrentStep();
