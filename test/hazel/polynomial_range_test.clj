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
