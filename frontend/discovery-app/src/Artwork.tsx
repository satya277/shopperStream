import type { ReactNode } from 'react';

// Original catalogue plates: vector illustrations keep the store independent of an image CDN.
const coffee = <><path d="M56 77h78l-22 39H79z" fill="#e4a77b"/><path d="M58 78q34 9 75 0M66 85l15 23m-6-21 11 22m1-21 5 23m7-23-1 24m14-25-8 24m19-26-12 23"/><path d="M78 116h36v8H78z" fill="#805437"/><path d="M80 124c0 12-18 25-16 38 1 11 17 15 34 15s33-5 34-15c1-13-19-28-19-38z" fill="#d2e7dd"/><path d="M72 149c17 3 35 6 52 0l6 12c-2 15-61 16-64 0z" fill="#81553a"/><path d="M118 131c28-12 31 22 11 22M120 137c15-6 15 9 7 11" fill="none"/></>;
const earbuds = <><g transform="rotate(-20 75 105)"><rect x="65" y="95" width="13" height="46" rx="6" fill="#e8e5d7"/><path d="M51 90q1-16 20-15c21 0 23 25 6 29q-26 7-26-14z" fill="#faf8ef"/><path d="M57 83v11m6-11v8"/></g><g transform="rotate(19 112 102)"><rect x="106" y="93" width="12" height="45" rx="6" fill="#e8e5d7"/><ellipse cx="113" cy="90" rx="17" ry="15" fill="#faf8ef"/><path d="M120 84v12m-5-10v7"/></g><path d="M51 146q42-13 84-3l-1 12q-2 20-36 22l-16 1q-27 0-30-16z" fill="#e7dfc9"/><path d="M54 152q35 9 78-3m-38 12h6"/></>;
const hoodie = <><path d="M75 91q-6-29 17-34 25-1 27 30l11 6 27 59-20 8-14-26 2 38q-31 7-58 0l2-39-15 28-20-10 27-56z" fill="#8a999b"/><path d="M76 88q16 12 41-1-4-22-21-20-16 3-20 21z" fill="#596b6b"/><path d="m76 91 19 14 21-16m-26 13-1 27m13-28 4 23m-22 21h23l7 14H78zm-16 23q28 4 56 0"/></>;
const shorts = <><path d="M62 84q34 6 65-1l20 78-44 8-10-37-9 37-45-9z" fill="#455b70"/><path d="M62 85q31 7 65-1l2 9q-35 7-69 0z" fill="#91a2ae"/><path d="M71 101q-2 16-16 22m59-23q4 13 16 19m-39-22 1 19m4-18 4 15m-48 38 31 6m25 0 31-6" stroke="#d6dbd5"/></>;
const tech = <><path d="m49 111 53-32q6-3 11 0l31 17q5 3 5 8v22q0 4-6 7l-54 31q-6 3-12 0l-28-17q-5-3-5-9v-18q0-5 5-9z" fill="#9fafba"/><path d="m47 114 35 20 65-36m-65 36v29" fill="none"/><path d="m96 137 11-7v5l-11 7zm19-11 13-7v5l-13 8z" fill="#38443d"/><path d="m83 97 15-9m4 8 10-5" stroke="#eff4ee"/></>;
const vessel = <><path d="M79 79h31l-2 19q21 19 22 41 6 34-37 34-40-1-35-32 1-15 21-43z" fill="#d9a475"/><ellipse cx="94" cy="79" rx="16" ry="4" fill="#887052"/><path d="M63 135q27 13 62 0m-65 8q28 14 66 0m-61 9q27 11 58 0" fill="none"/></>;
const bottle = <><path d="M87 68h18v16l8 9q10 10 10 25v41q-1 12-27 12t-27-12v-41q0-15 10-25l8-9z" fill="#8bb4a5"/><path d="M87 68h18v8H87zm-4 42q19 7 39 0m-39 9q20 7 39 0" fill="none"/><path d="M85 95h22v20H85z" fill="#f3ead4"/></>;
const fragrance = <><path d="M88 70h18v13H88z" fill="#805d43"/><path d="M84 83h26v12H84z" fill="#e1c994"/><path d="M76 95h42q7 0 7 8v48q0 12-28 12t-28-12v-48q0-8 7-8z" fill="#d8a477"/><path d="M77 111q27 8 41 0m-41 8q25 7 41 0" fill="none"/><path d="M87 127h20v15H87z" fill="#f2e7d0"/></>;
const folded = <><path d="m52 122 42-30 47 20-6 11-40 29-46-18z" fill="#a5a491"/><path d="m49 132 46 18 42-29v10l-41 30-47-19z" fill="#d0c8aa"/><path d="m58 104 42-28 37 17-4 18-40 26-40-17z" fill="#ad856d"/><path d="m55 112 38 17 44-30m-38-16-16 12 28 11" fill="none"/></>;

export function Mark() {
  return <svg aria-hidden="true" width="33" height="33" viewBox="0 0 36 36"><rect width="36" height="36" rx="10" fill="#205948"/><g stroke="#fff9e8" strokeWidth="2.6" fill="none" strokeLinecap="round"><path d="M7 15c7-8 14 7 22-1M7 21c7-8 14 7 22-1"/></g></svg>;
}

export function Plate({ name, category, detail = false }: { name: string; category: string; detail?: boolean }) {
  const c = category.toLowerCase(), n = name.toLowerCase();
  const theme = c === 'electronics' || c === 'beverages' ? 'sage' : c === 'apparel' || c === 'beauty' ? 'lilac' : 'sand';
  const art: ReactNode = /earbud/.test(n) ? earbuds : /shorts/.test(n) ? shorts : /hoodie/.test(n) ? hoodie :
    /pour.over/.test(n) ? coffee : /eau de parfum|eau de toilette|cologne/.test(n) ? fragrance :
    c === 'beverages' ? bottle : c === 'electronics' ? tech : c === 'apparel' ? folded : vessel;
  return <div className={`plate ${theme} ${detail ? 'large' : ''}`} aria-hidden="true">
    <span className="plate-code">SS / OBJECT STUDY</span>
    <svg viewBox="20 38 150 160"><ellipse cx="96" cy="177" rx="48" ry="5" fill="#27382b" opacity=".12"/>
      <g stroke="#364440" strokeLinejoin="round" strokeWidth="1.8" strokeLinecap="round">{art}</g>
    </svg>
    <span className="registration">+</span>
  </div>;
}

export function HeroPlate() {
  return <div className="hero-plate" aria-hidden="true"><div className="print-label">FIELD STUDIES <span>FIG. 01</span></div>
    <svg viewBox="0 0 330 210">
      <g stroke="#dce8ca" strokeWidth=".8" opacity=".45" fill="none">
        <ellipse cx="165" cy="126" rx="143" ry="66" transform="rotate(-21 165 126)"/>
        <ellipse cx="165" cy="126" rx="125" ry="53" transform="rotate(-21 165 126)"/>
      </g>
      <circle cx="165" cy="103" r="77" fill="#e8bb7e"/>
      <circle cx="89" cy="53" r="4" fill="#d7ecb0"/><path d="M246 64h21m-10.5-10.5v21" stroke="#ede1ba"/>
      <ellipse cx="165" cy="184" rx="65" ry="7" fill="#193e34"/>
      <g transform="translate(48 -33) scale(1.22)" stroke="#374b40" strokeWidth="1.8" strokeLinejoin="round" strokeLinecap="round">{coffee}</g>
    </svg>
    <div className="print-label"><span>01 / 03</span> THE MORNING RITUAL</div>
  </div>;
}
