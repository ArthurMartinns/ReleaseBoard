import { useEffect, useRef, useState } from "react";
import { api } from "./api";
import { unlisted } from "./monitor.mjs";

export default function useMonitor(repos, csrf) {
  const [snapshot, setSnapshot] = useState({
    reviews: [],
    projects: [],
    errors: [],
  });
  const [loading, setLoading] = useState(false);
  const checking = useRef(false);
  const attempts = useRef(new Map());
  const [notice, setNotice] = useState("");
  function inspect(id) {
    attempts.current.set(id, Date.now());
    return api("github/monitor/" + id, csrf, {});
  }
  async function check(review) {
    if (loading || checking.current) return;
    checking.current = true;
    setLoading(true);
    setNotice("");
    try {
      const live = await inspect(review.id);
      setSnapshot((prev) => {
        const project = prev.projects.find(
          (p) => p.repository === review.repository,
        );
        const entries = (project?.entries || []).filter(
          (e) => e.pull.number !== review.prNumber,
        );
        return {
          ...prev,
          reviews: prev.reviews.map((r) =>
            r.id === review.id ? { ...r, githubState: live.state } : r,
          ),
          errors: prev.errors.filter(
            (error) =>
              !error.startsWith(
                review.repository + " #" + review.prNumber + " · ",
              ),
          ),
          projects: [
            ...prev.projects.filter((p) => p !== project),
            {
              ...project,
              repository: review.repository,
              project: review.project,
              entries: [...entries, live],
            },
          ],
        };
      });
      setNotice(
        review.repository +
          " #" +
          review.prNumber +
          (live.state === "OPEN"
            ? " está em acompanhamento."
            : " está em Encerrados."),
      );
    } finally {
      checking.current = false;
      setLoading(false);
    }
  }
  const [pages, setPages] = useState(new Map());
  const [version, setVersion] = useState(0);
  useEffect(() => {
    let stopped = false,
      running = false,
      next = 0;
    async function sync() {
      if (running || checking.current || document.hidden || Date.now() < next)
        return;
      running = true;
      setLoading(true);
      setNotice("");
      const projects = [],
        errors = [];
      try {
        const reviews = await api("pull-requests");
        for (const repo of repos) {
          if (!repo.github) continue;
          const entries = [];
          let more = false;
          try {
            for (let page = 1; page <= (pages.get(repo.name) || 1); page++) {
              if (stopped) return;
              const batch = await api("github/monitor", csrf, {
                name: repo.name,
                project: repo.github,
                page,
              });
              entries.push(...batch);
              more = batch.length === 10;
              if (!more) break;
            }
            for (const review of unlisted(
              reviews,
              repo,
              entries,
              attempts.current,
            )) {
              if (stopped) return;
              try {
                entries.push(await inspect(review.id));
              } catch (e) {
                errors.push(
                  repo.name + " #" + review.prNumber + " · " + e.message,
                );
                if (e.status !== 404) break;
              }
            }
          } catch (e) {
            errors.push(repo.name + " · " + e.message);
          }
          projects.push({
            repository: repo.name,
            project: repo.github,
            entries,
            more,
          });
        }
        if (!stopped) {
          const states = new Map(
            projects.flatMap((p) =>
              p.entries.map((e) => [e.reviewId, e.state]),
            ),
          );
          setSnapshot({
            reviews: reviews.map((r) =>
              states.has(r.id) ? { ...r, githubState: states.get(r.id) } : r,
            ),
            projects,
            errors,
            time: new Date(),
          });
        }
      } catch (e) {
        if (!stopped)
          setSnapshot((previous) => ({
            ...previous,
            projects: [],
            errors: [e.message],
          }));
      } finally {
        running = false;
        next = Date.now() + 300000;
        if (!stopped) setLoading(false);
      }
    }
    sync();
    const timer = setInterval(sync, 15000);
    document.addEventListener("visibilitychange", sync);
    return () => {
      stopped = true;
      clearInterval(timer);
      document.removeEventListener("visibilitychange", sync);
    };
  }, [repos, csrf, pages, version]);
  return {
    ...snapshot,
    loading,
    check,
    notice,
    refresh: () => setVersion((v) => v + 1),
    more: (name) =>
      setPages((prev) => new Map(prev).set(name, (prev.get(name) || 1) + 1)),
  };
}
