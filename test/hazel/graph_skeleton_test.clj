(ns hazel.graph-skeleton-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.math.graph :as g]))

(defn oracle-reach [graph start target]
  (loop [pending [start] visited #{}]
    (if (empty? pending) false
      (let [u (peek pending) pending (pop pending)]
        (cond (= u target) true
              (visited u) (recur pending visited)
              :else (recur (into pending (get graph u)) (conj visited u)))))))

(deftest skeleton-preserves-only-reachability
  (let [graph {:a #{:b :d} :b #{:c} :c #{:d} :isolated #{}}
        {:keys [reduced omitted]} (g/reachability-skeleton graph)]
    (is (= #{[:a :d]} omitted))
    (is (= {:a #{:b} :b #{:c} :c #{:d} :d #{} :isolated #{}} reduced))
    (is (= #{:b :d} (:a graph))))
  (is (thrown? clojure.lang.ExceptionInfo
               (g/reachability-skeleton {:a #{:b} :b #{:a}})))
  (is (thrown? clojure.lang.ExceptionInfo
               (g/reachability-skeleton {:a #{:a}}))))

(deftest exhaustive-forward-dag-skeletons
  (let [vs (range 5) edges (vec (for [u vs v vs :when (< u v)] [u v]))]
    (doseq [mask (range (bit-shift-left 1 (count edges)))]
      (let [graph (reduce (fn [m [i [u v]]]
                            (if (bit-test mask i) (update m u conj v) m))
                          (zipmap vs (repeat #{})) (map-indexed vector edges))
            {:keys [reduced omitted]} (g/reachability-skeleton graph)]
        (is (every? (fn [[u v]] (oracle-reach reduced u v)) omitted))
        (is (every? (fn [[u v]] (= (oracle-reach graph u v)
                                  (oracle-reach reduced u v))) edges))
        (is (every? (fn [[u v]]
                      (not (oracle-reach (update reduced u disj v) u v)))
                    (for [[u neighbors] reduced v neighbors] [u v])))))))

(deftest width-matches-independent-incomparable-subset-oracle
  (let [vs (vec (range 5))
        edges (vec (for [u vs v vs :when (< u v)] [u v]))]
    (doseq [mask (range (bit-shift-left 1 (count edges)))]
      (let [graph (reduce (fn [m [i [u v]]]
                            (if (bit-test mask i) (update m u conj v) m))
                          (zipmap vs (repeat #{})) (map-indexed vector edges))
            report (g/poset-width-profile graph)
            oracle (reduce max 0
                           (for [subset (range 32)
                                 :let [chosen (filter #(bit-test subset %) vs)]
                                 :when (not-any? (fn [[u v]] (oracle-reach graph u v))
                                                 (for [u chosen v chosen :when (not= u v)] [u v]))]
                             (count chosen)))]
        (is (= oracle (:width report) (count (:antichain report)) (count (:chains report))))
        (is (<= (:depth-layer-lower-bound report) oracle))
        (is (= (set vs) (set (mapcat identity (:chains report))))))))
  (let [r (g/poset-width-profile {0 #{1 2 3} 1 #{} 2 #{} 3 #{} 4 #{} 5 #{}})]
    (is (= 5 (:width r)))
    (is (= 3 (:depth-layer-lower-bound r)))
    (is (= #{1 2 3 4 5} (set (:antichain r)))))
  (is (= {:width 0 :depth-layer-lower-bound 0 :antichain [] :chains []}
         (g/poset-width-profile {})))
  (is (thrown? clojure.lang.ExceptionInfo (g/poset-width-profile {0 #{1} 1 #{0}}))))


(deftest finite-coloring-witnesses-and-exhaustive-oracle
  (let [vs (range 4)
        edges (vec (for [u vs v vs :when (< u v)] [u v]))]
    (doseq [mask (range 64)]
      (let [graph (reduce (fn [g [i [u v]]]
                            (if (bit-test mask i) (-> g (update u conj v) (update v conj u)) g))
                          (zipmap vs (repeat #{})) (map-indexed vector edges))
            assignments (for [a vs b vs c vs d vs] [a b c d])
            valid? (fn [a] (every? (fn [[u v]] (or (not (contains? (graph u) v))
                                                    (not= (a u) (a v)))) edges))
            oracle (reduce min 4 (map #(count (set %)) (filter valid? assignments)))
            r (g/finite-color-profile graph)]
        (is (= oracle (:chromatic r)))
        (is (every? valid? [(:optimal r) (:label-witness r) (:degree-witness r)]))
        (is (<= oracle (:label-greedy r)))
        (is (<= oracle (:degree-greedy r))))))
  (let [graph {0 #{3 5} 1 #{2 4} 2 #{1 5} 3 #{0 4} 4 #{1 3 5} 5 #{0 2 4}}
        r (g/finite-color-profile graph)]
    (is (= 2 (:chromatic r)))
    (is (= 4 (:label-greedy r))))
  (is (thrown? clojure.lang.ExceptionInfo (g/finite-color-profile {0 #{0}})))
  (is (thrown? clojure.lang.ExceptionInfo (g/finite-color-profile {0 #{1} 1 #{}}))))

(defn- det-small [rows]
  (if (empty? rows) 1N
      (reduce +' 0N
              (map-indexed
               (fn [i a] (*' (if (even? i) 1 -1) a
                             (det-small (mapv (fn [row]
                                               (vec (concat (take i row) (drop (inc i) row))))
                                             (rest rows)))))
               (first rows)))))

(deftest finite-tree-counts-agree-with-independent-cofactors
  (let [vs (vec (range 5)) es (vec (for [u vs v vs :when (< u v)] [u v]))]
    (doseq [mask (range 1024)]
      (let [g (reduce (fn [m [i [u v]]]
                        (if (bit-test mask i) (-> m (update u conj v) (update v conj u)) m))
                      (zipmap vs (repeat #{})) (map-indexed vector es))
            r (g/finite-tree-profile g)
            cofactor (det-small (mapv (fn [u] (mapv (fn [v]
                                                      (cond (= u v) (count (g u))
                                                            (contains? (g u) v) -1
                                                            :else 0)) (rest vs))) (rest vs)))]
        (is (= cofactor (:trees r)))
        (is (= (* 4 cofactor) (reduce +' 0N (vals (:edge-inclusion r))))))))
  (let [complete (into {} (for [u (range 5)] [u (disj (set (range 5)) u)]))
        r (g/finite-tree-profile complete)]
    (is (= 125 (:trees r)))
    (is (every? #(= 50 %) (vals (:edge-inclusion r)))))
  (is (= {:trees 1N :edge-inclusion {}} (g/finite-tree-profile {0 #{}})))
  (is (= 0 (:trees (g/finite-tree-profile {0 #{} 1 #{}}))))
  (is (= {[0 1] 1N [1 2] 1N}
         (:edge-inclusion (g/finite-tree-profile {0 #{1} 1 #{0 2} 2 #{1}}))))
  (is (thrown? clojure.lang.ExceptionInfo (g/finite-tree-profile {0 #{1} 1 #{}}))))

(deftest independent-parent-assignment-counts-explain-the-degree-proxy
  (let [vs (vec (range 5)) es (vec (for [u vs v vs :when (< u v)] [u v]))]
    (doseq [mask (range 1024)]
      (let [g (reduce (fn [m [i [u v]]]
                        (if (bit-test mask i) (-> m (update u conj v) (update v conj u)) m))
                      (zipmap vs (repeat #{})) (map-indexed vector es))
            r (g/finite-parent-choice-profile g 0)]
        (is (= (:assignments r) (reduce *' 1N (map #(count (g %)) (rest vs)))))
        (is (= (:rooted-trees r) (:trees (g/finite-tree-profile g))))
        (is (= (:cyclic-assignments r) (reduce +' 0N (vals (:shortest-cycle-lengths r))))))))
  (let [complete (into {} (for [u (range 5)] [u (disj (set (range 5)) u)]))
        r (g/finite-parent-choice-profile complete 0)]
    (is (= 256 (:assignments r)))
    (is (= 125 (:rooted-trees r)))
    (is (= 131 (:cyclic-assignments r))))
  (let [path {0 #{1} 1 #{0 2} 2 #{1 3} 3 #{2 4} 4 #{3}}
        r (g/finite-parent-choice-profile path 0)]
    (is (= {:assignments 8N :rooted-trees 1N :cyclic-assignments 7N :shortest-cycle-lengths {2 7N}} r)))
  (let [g {0 #{} 1 #{2} 2 #{1}}]
    (is (= {:assignments 1N :rooted-trees 0N :cyclic-assignments 1N :shortest-cycle-lengths {2 1N}}
           (g/finite-parent-choice-profile g 0))))
  (is (thrown? clojure.lang.ExceptionInfo (g/finite-parent-choice-profile {0 #{}} 1))))


(defn- choose-edges [es k]
  (cond (zero? k) [[]]
        (< (count es) k) []
        :else (concat (map #(cons (first es) %) (choose-edges (rest es) (dec k)))
                      (choose-edges (rest es) k))))

(deftest joint-tree-inclusion-matches-literally-enumerated-subsets
  (let [counts (atom [0 0 0 0 0])]
    (doseq [n (range 1 6)
            :let [vs (vec (range n))
                  es (vec (for [u vs v vs :when (< u v)] [u v]))]
            mask (range (bit-shift-left 1 (count es)))]
      (let [chosen (vec (keep-indexed (fn [i e] (when (bit-test mask i) e)) es))
            adjacency (fn [xs]
                        (reduce (fn [m [u v]] (-> m (update u conj v) (update v conj u)))
                                (zipmap vs (repeat #{})) xs))
            graph (adjacency chosen)
            literal (filter (fn [xs]
                              (let [a (adjacency xs)]
                                (every? #(oracle-reach a 0 %) vs)))
                            (choose-edges chosen (dec n)))
            total (count literal)
            report (g/finite-tree-pair-profile graph)]
        (is (= total (:trees report)))
        (swap! counts update 0 inc)
        (swap! counts update 1 + total)
        (doseq [i (range (count chosen)) j (range (inc i) (count chosen))]
          (let [e (chosen i) f (chosen j)
                c (count (filter #(and (some #{e} %) (some #{f} %)) literal))
                a (count (filter #(some #{e} %) literal))
                b (count (filter #(some #{f} %) literal))
                gap (- (* a b) (* c total))]
            (is (= c (get (:pair-inclusion report) [e f])))
            (is (= gap (get (:negative-association-gap report) [e f])))
            (is (not (neg? gap)))
            (swap! counts update 2 inc)
            (when (pos? total)
              (swap! counts update (if (pos? gap) 3 4) inc))))))
    (is (= [1099 8136 11766 7179 3270] @counts)))
  (let [complete (into {} (for [u (range 5)] [u (disj (set (range 5)) u)]))
        r (g/finite-tree-pair-profile complete)]
    (is (= 15 (get (:pair-inclusion r) [[0 1] [0 2]])))
    (is (= 20 (get (:pair-inclusion r) [[0 1] [2 3]])))
    (is (= 625 (get (:negative-association-gap r) [[0 1] [0 2]])))
    (is (= 0 (get (:negative-association-gap r) [[0 1] [2 3]]))))
  (is (empty? (:pair-inclusion (g/finite-tree-pair-profile {0 #{}}))))
  (is (thrown? clojure.lang.ExceptionInfo (g/finite-tree-pair-profile {0 #{1} 1 #{}}))))
