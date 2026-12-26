(ns hazel.polynomial-range-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.math.polynomial :as p]))

(deftest sparse-exact-unit-range
  (is (= {:bernstein [0N 1/2 0N] :bounds [0N 1/2]}
         (p/unit-range {[1] 1N [2] -1N})))
  (is (= {:bernstein [0N] :bounds [0N 0N]} (p/unit-range {})))
  (is (= [1/3 1/3] (:bounds (p/unit-range {[0] 1/3}))))
  (doseq [bad [{[0 1] 1} {[33] 1} {[-1] 1} {[0] 1.0} {0 1} []]]
    (is (thrown? clojure.lang.ExceptionInfo (p/unit-range bad))))
  (doseq [a (range -2 3) b (range -2 3) c (range -2 3)]
    (let [poly {[0] a [1] b [2] c}
          [lo hi] (:bounds (p/unit-range poly))
          prefixes [a (+ a b) (+ a b c)]]
      (is (<= (apply min prefixes) lo hi (apply max prefixes)))
      (doseq [i (range 9)]
        (is (<= lo (p/evaluate poly [(/ i 8)]) hi))))))


(deftest total-degree-exceeds-machine-range-with-valid-coordinate-exponents
  (let [m Long/MAX_VALUE
        result (p/multiply (p/monomial [m 0]) (p/monomial [0 2]))]
    (is (= {[m 2] 1N} result))
    (is (= (+' m 2) (p/degree result)))
    (is (= (+' m 1) (p/degree (p/derivative result 0))))
    (is (= (+' m m) (p/degree (p/monomial [m m]))))))

(deftest coordinate-exponent-overflow-is-explicit
  (let [m Long/MAX_VALUE]
    (is (= {[m] 1N} (p/multiply (p/monomial [(dec m)]) (p/monomial [1]))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (p/multiply (p/monomial [m]) (p/monomial [1]))))
    (is (= {[m 1] 1N} (p/multiply (p/monomial [m 0]) (p/monomial [0 1]))))))

(deftest addition-preserves-single-variable-ring
  (let [a (p/monomial [2 0]) b (p/monomial [1 1]) c (p/monomial [1])]
    (is (= {[2 0] 1N [1 1] 1N} (p/add a b)))
    (is (= a (p/add a {})))
    (is (= c (p/add {} c)))
    (is (thrown? clojure.lang.ExceptionInfo (p/add a c)))
    (is (thrown? clojure.lang.ExceptionInfo (p/clean {[2 0] 1N [1] 2N})))
    (is (= {[2 0] 1N} (p/clean {[2 0] 1N [1] 0N})))
    (is (= {} (p/add a (p/scale -1 a))))))

(deftest exact-basis-order-independent-composition-oracle
  (letfn [(product [dimensions order]
            (if (zero? dimensions) [[]]
                (for [x (range (inc order))
                      tail (product (dec dimensions) order)]
                  (into [x] tail))))]
    (doseq [dimensions (range 1 6) order (range 6)]
      (let [expected (->> (product dimensions order)
                          (filter #(<= (reduce + %) order))
                          (sort-by #(vector (reduce + %) %)) vec)]
        (is (= expected (p/basis dimensions order))))))
  ;; A constant ring may have many formal variables but exactly one term.
  (is (= [(vec (repeat 10000 0))] (p/basis 10000 0))))


(deftest bounded-root-witness-reconstructs-integer-multisets
  (letfn [(samples [n lo]
            (if (zero? n) [[]] (for [x (range lo 6) xs (samples (dec n) x)] (into [x] xs))))
          (product-coefficients [roots]
            (reduce (fn [cs x] (mapv +' (conj cs 0) (into [0] (map #(*' (- x) %) cs)))) [1] roots))]
    (doseq [n (range 2 5) roots (samples n -5)]
      (is (= roots (p/bounded-integer-root-multiset (product-coefficients roots) 5))))
    (doseq [roots [[-9 -5 -1 7 8] [-8 -7 1 5 9] [0 0 0] [-3 -3 2 2]]]
      (is (= roots (p/bounded-integer-root-multiset (product-coefficients roots) 9))))
    (is (= [] (p/bounded-integer-root-multiset [1] 0)))
    (is (nil? (p/bounded-integer-root-multiset [1 0 1] 9)))
    (is (nil? (p/bounded-integer-root-multiset [1 -10] 9)))
    (is (nil? (p/bounded-integer-root-multiset [1 -1 -110] 9)))
    (is (thrown? clojure.lang.ExceptionInfo (p/bounded-integer-root-multiset [2 0] 9)))))

(deftest toeplitz-order-two-finite-exact-witness
  (letfn [(vectors [n]
            (if (zero? n) [[]]
                (for [tail (vectors (dec n)) a (range 1 5)] (conj tail a))))
          (adjacent-log-concave? [xs]
            (every? (fn [[a b c]] (>= (*' b b) (*' a c)))
                    (partition 3 1 xs)))]
    (let [samples (mapcat vectors (range 1 6))
          checked (mapv (fn [xs] [xs (p/toeplitz-shape-witness xs)]) samples)]
      (is (= 1364 (count checked)))
      (is (= 198 (count (filter (comp nil? second) checked))))
      (doseq [[xs witness] checked]
        (is (= (adjacent-log-concave? xs) (nil? witness)))
        (when witness
          (let [[[a b] [c d]] (:entries witness)
                [i j] (:rows witness) [k l] (:columns witness)]
            (is (= [[(xs (- k i)) (xs (- l i))]
                    [(xs (- k j)) (xs (- l j))]] (:entries witness)))
            (is (= (-' (*' a d) (*' b c)) (:determinant witness)))
            (is (neg? (:determinant witness)))))))
    (is (= {:rows [0 1] :columns [1 2] :entries [[2 6] [1 2]]
            :determinant -2}
           (p/toeplitz-shape-witness [1 2 6 5 6])))
    (is (nil? (p/toeplitz-shape-witness [1/3 2/3 1/3])))
    (is (nil? (p/toeplitz-shape-witness [Long/MAX_VALUE Long/MAX_VALUE Long/MAX_VALUE])))
    (doseq [bad [[] [1 0 1] [1 -1] [1.0] (vec (repeat 65 1))]]
      (is (thrown? clojure.lang.ExceptionInfo (p/toeplitz-shape-witness bad))))))
