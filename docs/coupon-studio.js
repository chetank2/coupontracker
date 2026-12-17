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

// Set only after checking the public listing and Android package on Indus Appstore.
const verifiedListing = '';

function isCouponListing(value) {
  return /^https:\/\/(?:www\.)?indusappstore\.com\/apps\/[a-z0-9-]+\/[a-z0-9-]+\/com\.example\.coupontracker\/?(?:\?id=com\.example\.coupontracker&page=details)?$/.test(value);
}

if (isCouponListing(verifiedListing)) {
  const store = document.querySelector('.store');
  const link = store.querySelector('a');
  const scan = store.querySelector('.scan');
  link.href = verifiedListing;
  link.removeAttribute('aria-disabled');
  link.textContent = 'Download on Indus Appstore';

  // The link works independently of the optional desktop QR preview.
  const library = document.createElement('script');
  library.src = './vendor/qrcode.js';
  library.onload = () => {
    const code = qrcode(0, 'M');
    code.addData(link.href);
    code.make();
    scan.innerHTML = code.createSvgTag({ scalable: true });
    const show = () => { scan.hidden = false; };
    const hide = () => { scan.hidden = true; };
    store.addEventListener('mouseenter', show);
    store.addEventListener('mouseleave', () => {
      if (document.activeElement !== link) hide();
    });
    link.addEventListener('focus', show);
    link.addEventListener('blur', hide);
    document.addEventListener('keydown', event => {
      if (event.key === 'Escape') hide();
    });
    if (store.matches(':hover') || document.activeElement === link) show();
  };
  document.head.append(library);
}
