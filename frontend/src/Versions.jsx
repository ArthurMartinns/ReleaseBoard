import { useState } from "react";
import { ArrowLeft, Minus, Plus } from "lucide-react";
import { compareVersions } from "./ruleDiff.mjs";

function authorOf(version) {
  if (!version.recordedAt) return "Configuração anterior ao versionamento";
  const date = new Date(version.recordedAt).toLocaleString("pt-BR", {
    dateStyle: "short",
    timeStyle: "short",
  });
  return version.author + " · " + date;
}

function RuleList({ rules, icon: Icon }) {
  return (
    <ul className="divide-y divide-zinc-800">
      {rules.map((rule, i) => (
        <li key={i} className="flex gap-2 py-3 items-baseline wrap-anywhere">
          {Icon && <Icon aria-hidden size={14} className="shrink-0" />}
          <div className="min-w-0 flex-1">
            <p>
              {rule.check} <span className="muted">· {rule.source}</span>
            </p>
            <code className="muted">{rule.pattern}</code>
          </div>
        </li>
      ))}
    </ul>
  );
}

export function RuleSnapshot({ version }) {
  if (!version)
    return (
      <p className="muted mt-3">
        Avaliação anterior ao versionamento das regras.
      </p>
    );
  return (
    <details className="mt-4 border-y border-zinc-800 py-3">
      <summary className="cursor-pointer text-teal-200">
        Regras da avaliação · v{version.version} ({version.rules.length})
      </summary>
      <p className="mt-3 muted">{authorOf(version)}</p>
      <p className="muted">{version.github || "Sem vínculo com o GitHub"}</p>
      <RuleList rules={version.rules} />
    </details>
  );
}

export function RuleChanges({ before, after }) {
  const { added, removed, reordered, linkChanged } = compareVersions(
    before,
    after,
  );
  return (
    <div className="mt-3 wrap-anywhere">
      {linkChanged && (
        <p className="mb-3">
          GitHub · {before.github || "Sem vínculo"} →{" "}
          {after.github || "Sem vínculo"}
        </p>
      )}
      {reordered && <p className="mb-3">A ordem das regras mudou.</p>}
      {!added.length && !removed.length && !reordered && (
        <p className="muted">As regras são idênticas.</p>
      )}
      {removed.length > 0 && (
        <div>
          <h3 className="text-rose-300">Removidas ({removed.length})</h3>
          <RuleList rules={removed} icon={Minus} />
        </div>
      )}
      {added.length > 0 && (
        <div>
          <h3 className="text-teal-300">Adicionadas ({added.length})</h3>
          <RuleList rules={added} icon={Plus} />
        </div>
      )}
    </div>
  );
}

export default function Versions({ name, versions, go }) {
  const [index, setIndex] = useState(0);
  const [base, setBase] = useState(1);
  const selected = versions[index];
  return (
    <div className="grid gap-5 min-w-0">
      <button
        className="flex items-center gap-2 text-teal-300 justify-self-start"
        onClick={() => go(1)}
      >
        <ArrowLeft size={15} /> Repositórios
      </button>
      <div className="grid gap-5 xl:grid-cols-[19rem_minmax(0,1fr)] items-start">
        <section className="panel min-w-0">
          <h2 className="wrap-anywhere">{name}</h2>
          <div className="mt-3 max-h-80 xl:max-h-[60vh] overflow-y-auto divide-y divide-zinc-800">
            {versions.map((v, i) => (
              <button
                key={v.version}
                aria-pressed={index === i}
                onClick={() => {
                  setIndex(i);
                  setBase(i + 1);
                }}
                className="block w-full text-left px-3 py-3 border-l-2 border-transparent aria-pressed:border-teal-300 aria-pressed:bg-zinc-800 hover:bg-zinc-800/60 wrap-anywhere"
              >
                <span className="font-medium">Versão {v.version}</span>
                {i === 0 && <span className="text-teal-300 ml-2">Atual</span>}
                <span className="muted block mt-1">{authorOf(v)}</span>
              </button>
            ))}
          </div>
        </section>
        <section className="panel min-w-0 wrap-anywhere">
          <div className="flex items-start justify-between gap-4 flex-wrap">
            <div>
              <h2>Versão {selected.version}</h2>
              <p className="muted mt-1">{authorOf(selected)}</p>
              <p className="muted">
                {selected.github || "Sem vínculo com o GitHub"}
              </p>
            </div>
            {versions[base] && (
              <label>
                Comparar com
                <select
                  value={base}
                  onChange={(e) => setBase(Number(e.target.value))}
                >
                  {versions.map(
                    (v, i) =>
                      i > index && (
                        <option key={v.version} value={i}>
                          Versão {v.version}
                        </option>
                      ),
                  )}
                </select>
              </label>
            )}
          </div>
          {versions[base] && (
            <div className="border-t border-zinc-800 mt-5 pt-4">
              <h3 className="font-medium">
                Mudanças de v{versions[base].version} para v{selected.version}
              </h3>
              <RuleChanges before={versions[base]} after={selected} />
            </div>
          )}
          <div className="mt-4 border-t border-zinc-800 pt-4">
            <h3 className="font-medium">
              Todas as regras ({selected.rules.length})
            </h3>
            <RuleList rules={selected.rules} />
          </div>
        </section>
      </div>
    </div>
  );
}
