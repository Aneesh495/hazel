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
