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
