(ns hazel.math.graph
  "Deterministic graph traversal without call-stack depth proportional to graph size."
  (:require [clojure.set :as set]))

(defn vertices [graph]
  (set (concat (keys graph) (mapcat seq (vals graph)))))

(defn reverse-graph [graph]
  (reduce-kv (fn [r u vs]
               (reduce #(update %1 %2 (fnil conj #{}) u) r vs))
             (zipmap (vertices graph) (repeat #{})) graph))

(defn reachable [graph start]
  (loop [queue (conj clojure.lang.PersistentQueue/EMPTY start) seen #{start}]
    (if (empty? queue) seen
        (let [v (peek queue) fresh (set/difference (set (get graph v #{})) seen)]
          (recur (into (pop queue) (sort-by pr-str fresh)) (into seen fresh))))))

(defn finishing-order [graph]
  (loop [roots (sort-by pr-str (vertices graph)) seen #{} order []]
    (if (empty? roots) order
        (let [root (first roots)]
          (if (seen root)
            (recur (rest roots) seen order)
            (let [[seen order]
                  (loop [stack [[root false]] seen seen order order]
                    ;; A post-visit marker replaces recursive return. This keeps
                    ;; deep reaction/state graphs off the JVM call stack.
                    (if (empty? stack) [seen order]
                        (let [[v expanded?] (peek stack) stack (pop stack)]
                          (cond expanded? (recur stack seen (conj order v))
                                (seen v) (recur stack seen order)
                                :else (recur (into (conj stack [v true])
                                                   (map #(vector % false)
                                                        (reverse (sort-by pr-str (get graph v #{})))))
                                             (conj seen v) order)))))]
              (recur (rest roots) seen order)))))))

(defn strongly-connected [graph]
  (let [reverse (reverse-graph graph)]
    (loop [order (rseq (finishing-order graph)) assigned #{} components []]
      (if (empty? order) components
          (let [v (first order)]
            (if (assigned v) (recur (rest order) assigned components)
                ;; Assigned vertices must not be crossed in the reversed search.
                (let [component (loop [stack [v] found #{}]
                                  (if (empty? stack) found
                                      (let [x (peek stack) stack (pop stack)]
                                        (if (or (assigned x) (found x))
                                          (recur stack found)
                                          (recur (into stack (get reverse x #{})) (conj found x))))))]
                  (recur (rest order) (into assigned component) (conj components component)))))))))

(defn weak-components [graph]
  (strongly-connected (merge-with set/union graph (reverse-graph graph))))

(defn closed-components [graph]
  (filterv (fn [component]
             (every? #(set/subset? (set (get graph % #{})) component) component))
           (strongly-connected graph)))

(defn reachability-skeleton
  "Unique simple DAG cover for unweighted reachability only. Does not alter the
   original graph or preserve edge labels, weights, or direct-edge meaning."
  [graph]
  (let [vs (vertices graph)
        order (finishing-order graph)
        position (zipmap order (range))]
    (when (some (fn [[u neighbors]]
                  (some #(>= (position %) (position u)) neighbors)) graph)
      (throw (ex-info "Reachability skeleton requires a DAG" {})))
    (let [closure (reduce (fn [c u]
                            (assoc c u
                                   (reduce (fn [xs v] (into (conj xs v) (get c v)))
                                           #{} (get graph u #{}))))
                          {} order)
          reduced (into {} (for [u vs
                                 :let [neighbors (set (get graph u #{}))
                                       covered (reduce into #{} (map closure neighbors))]]
                             [u (set/difference neighbors covered)]))
          omitted (set (for [[u neighbors] graph v neighbors
                             :when (not (contains? (get reduced u) v))]
                         [u v]))]
      {:reduced reduced :omitted omitted})))

(defn poset-width-profile
  "Exact finite DAG reachability poset width. Depth layers are only a lower
   bound. Returns an incomparable antichain and an equally sized partition
   into chains as independent mathematical witnesses; not a scheduling claim."
  [graph]
  (let [vs (vec (sort-by pr-str (vertices graph)))
        order (finishing-order graph)
        pos (zipmap order (range))]
    (when (> (count vs) 128)
      (throw (ex-info "Finite poset profile supports at most 128 vertices" {})))
    (when (some (fn [[u neighbors]] (some #(>= (pos %) (pos u)) neighbors)) graph)
      (throw (ex-info "Poset profile requires a DAG" {})))
    (let [closure (into {} (map (fn [u] [u (disj (reachable graph u) u)]) vs))
          right (atom {})
          ;; Augment over strict comparability, not just original graph edges.
          augment (fn augment [u seen]
                    (some (fn [v]
                            (when-not (contains? @seen v)
                              (swap! seen conj v)
                              (when (or (not (contains? @right v))
                                        (augment (get @right v) seen))
                                (swap! right assoc v u)
                                true)))
                          (sort-by pr-str (closure u))))]
      (doseq [u vs] (augment u (atom #{})))
      (let [successor (set/map-invert @right)
            roots (remove #(contains? @right %) vs)
            chains (mapv (fn [u]
                           (loop [v u chain []]
                             (let [chain (conj chain v)]
                               (if (contains? successor v)
                                 (recur (successor v) chain)
                                 chain)))) roots)
            ;; Alternating reachability from unmatched left copies produces
            ;; a minimum vertex cover; the vertices outside both copies
            ;; of that cover are a maximum antichain of the original poset.
            starts (mapv #(vector :left %) (remove #(contains? successor %) vs))
            reached (loop [pending starts seen #{}]
                      (if (empty? pending) seen
                        (let [[side u :as node] (peek pending) pending (pop pending)]
                          (if (seen node) (recur pending seen)
                            (let [next (if (= side :left)
                                         (for [v (closure u)
                                               :when (or (not (contains? successor u)) (not= v (successor u)))]
                                           [:right v])
                                         (if (contains? @right u) [[:left (@right u)]] []))]
                              (recur (into pending next) (conj seen node)))))))
            anti (filterv #(and (reached [:left %]) (not (reached [:right %]))) vs)
            depth (reduce (fn [d u]
                            (assoc d u (reduce max 0 (for [v vs :when (contains? (closure v) u)]
                                                     (inc (get d v 0))))))
                          {} (reverse order))
            lower (reduce max 0 (vals (frequencies (vals depth))))
            width (- (count vs) (count @right))]
        (when-not (and (= width (count anti) (count chains))
                       (= (count vs) (count (mapcat identity chains)))
                       (= (set vs) (set (mapcat identity chains)))
                       (every? (fn [chain] (every? (fn [[a b]] (contains? (closure a) b))
                                                   (partition 2 1 chain))) chains)
                       (not-any? (fn [[a b]] ((closure a) b))
                                 (for [a anti b anti :when (not= a b)] [a b])))
          (throw (ex-info "Finite poset witnesses disagree" {})))
        {:width width :depth-layer-lower-bound lower :antichain anti :chains chains}))))


(defn finite-color-profile
  "Exact finite simple undirected graph coloring (at most six integer vertices).
   Returns a canonical optimum and two greedy witnesses; no application to
   the reaction/state graph or its runtime behavior."
  [graph]
  (let [vs (vec (sort (vertices graph)))
        n (count vs)]
    (when (or (> n 6) (not-every? integer? vs)
              (some (fn [u] (or (contains? (get graph u #{}) u)
                                (some #(not (contains? (get graph % #{}) u))
                                      (get graph u #{})))) vs))
      (throw (ex-info "Expected finite simple undirected graph" {})))
    (letfn [(valid-color? [assigned u color]
              (not-any? #(= color (get assigned %)) (get graph u #{})))
            (exact [remaining assigned used k]
              (if (empty? remaining) assigned
                  (let [u (first remaining)]
                    (some (fn [c]
                            (when (valid-color? assigned u c)
                              (exact (rest remaining) (assoc assigned u c)
                                     (max used (inc c)) k)))
                          (range (min k (inc used)))))))
            (greedy [degree?]
              (let [ordered (if degree? (sort-by (fn [u] [(- (count (get graph u #{}))) u]) vs) vs)]
                (reduce (fn [a u] (assoc a u (first (filter #(valid-color? a u %) (range n)))))
                        {} ordered)))
            (color-count [a] (count (set (vals a))))]
      (let [optimum (some #(exact vs {} 0 %) (range (inc n)))
            label (greedy false) degree (greedy true)]
        {:chromatic (color-count optimum) :optimal optimum
         :label-greedy (color-count label) :label-witness label
         :degree-greedy (color-count degree) :degree-witness degree}))))

(defn finite-tree-profile
  "Finite simple undirected graph with 1..6 integer vertices. Count spanning
   trees and exact per-edge inclusion counts by acyclic partition search.
   This is abstract graph mathematics, not an operational graph diagnostic."
  [graph]
  (let [vs (vec (sort (vertices graph))) n (count vs)]
    (when (or (not (<= 1 n 6)) (not-every? integer? vs)
              (some (fn [u] (or (contains? (get graph u #{}) u)
                                (some #(not (contains? (get graph % #{}) u))
                                      (get graph u #{})))) vs))
      (throw (ex-info "Expected bounded finite simple undirected graph" {})))
    (let [edges (vec (for [u vs v (sort (get graph u #{})) :when (< u v)] [u v]))
          counts (volatile! (zipmap edges (repeat 0N)))
          total (volatile! 0N)]
      (letfn [(visit [i labels chosen]
                (cond
                  (= (count chosen) (dec n))
                  (do (vswap! total +' 1)
                      (doseq [e chosen] (vswap! counts update e +' 1)))
                  (or (= i (count edges))
                      (< (+ (count chosen) (- (count edges) i)) (dec n))) nil
                  :else
                  (let [[u v :as e] (edges i) a (labels u) b (labels v)]
                    (visit (inc i) labels chosen)
                    (when (not= a b)
                      (visit (inc i)
                             (into {} (map (fn [[k label]] [k (if (= label b) a label)]) labels))
                             (conj chosen e))))))]
        (visit 0 (zipmap vs vs) []))
      {:trees @total :edge-inclusion @counts})))

(defn finite-parent-choice-profile
  "Abstract finite simple undirected graph, 1..6 integer labels. For a fixed
   root, count assignments of one neighbor to each other label. A valid
   rooted tree has no directed cycle before reaching the root. Report the
   number of invalid assignments by shortest cycle length, distinguishing
   the naive product of degrees from the actual tree count."
  [graph root]
  (let [vs (vec (sort (vertices graph))) n (count vs)]
    (when (or (not (<= 1 n 6)) (not-every? integer? vs)
              (not (some #{root} vs))
              (some (fn [u] (or (contains? (get graph u #{}) u)
                                (some #(not (contains? (get graph % #{}) u))
                                      (get graph u #{})))) vs))
      (throw (ex-info "Expected bounded finite simple undirected graph and root" {})))
    (let [others (vec (remove #{root} vs))
          count-all (volatile! 0N)
          count-valid (volatile! 0N)
          cycles (volatile! (sorted-map))]
      (letfn [(cycle-length [parents start]
                (loop [u start seen {} depth 0]
                  (cond (= u root) nil
                        (contains? seen u) (- depth (seen u))
                        :else (recur (parents u) (assoc seen u depth) (inc depth)))))
              (visit [i parents]
                (if (= i (count others))
                  (do (vswap! count-all +' 1)
                      (if-let [shortest (seq (keep #(cycle-length parents %) others))]
                        (vswap! cycles update (apply min shortest) (fnil +' 0N) 1N)
                        (vswap! count-valid +' 1)))
                  (let [u (others i)]
                    (doseq [v (sort (get graph u #{}))]
                      (visit (inc i) (assoc parents u v))))))]
        (visit 0 {}))
      {:assignments @count-all :rooted-trees @count-valid
       :cyclic-assignments (-' @count-all @count-valid)
       :shortest-cycle-lengths @cycles})))


(defn- tree-cofactor [rows]
  (if (empty? rows) 1N
      (reduce +' 0N
              (map-indexed
               (fn [i a]
                 (*' (if (even? i) 1 -1) a
                     (tree-cofactor (mapv (fn [row]
                                           (vec (concat (take i row) (drop (inc i) row))))
                                         (rest rows)))))
               (first rows)))))

(defn finite-tree-pair-profile
  "Exact joint inclusion of distinct edges in spanning trees of a finite
   simple abstract graph (1..6 integer vertices). Forcing two edges and
   contracting them preserves parallel-edge multiplicities; loops disappear.
   Gaps are unnormalized negative covariances, not probabilities. A disconnected
   graph has zero counts and gaps; no uniform tree distribution is implied."
  [graph]
  (let [{:keys [trees edge-inclusion] :as profile} (finite-tree-profile graph)
        vs (vec (sort (vertices graph)))
        es (vec (sort (keys edge-inclusion)))
        contract (fn [labels [u v]]
                   (let [a (labels u) b (labels v)]
                     (into {} (map (fn [[k x]] [k (if (= x b) a x)]) labels))))
        joint (fn [e f]
                (let [labels (reduce contract (zipmap vs vs) [e f])
                      classes (vec (sort (set (vals labels))))
                      indices (zipmap classes (range))
                      m (count classes)
                      lap (reduce (fn [rows [u v]]
                                    (let [a (indices (labels u)) b (indices (labels v))]
                                      (if (= a b) rows
                                          (-> rows
                                              (update-in [a a] inc)
                                              (update-in [b b] inc)
                                              (update-in [a b] dec)
                                              (update-in [b a] dec)))))
                                  (vec (repeat m (vec (repeat m 0N)))) es)]
                  (tree-cofactor (mapv #(subvec % 1) (subvec lap 1)))))
        pairs (for [i (range (count es)) j (range (inc i) (count es))]
                [(es i) (es j)])
        counts (into (sorted-map) (map (fn [[e f :as pair]] [pair (joint e f)]) pairs))]
    (assoc profile
           :pair-inclusion counts
           :negative-association-gap
           (into (sorted-map)
                 (map (fn [[[e f :as pair] c]]
                        [pair (-' (*' (edge-inclusion e) (edge-inclusion f)) (*' trees c))])
                      counts)))))
