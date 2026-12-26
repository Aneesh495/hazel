(ns hazel.linear-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.math.linear :as l]
            [hazel.math.symmetric :as sym]))

(deftest exact-reconstruction
  (let [a [[2 1 -1] [-3 -1 2] [-2 1 2]] b [8 -11 -3] x (l/solve a b)]
    (is (= [2 3 -1] x))
    (is (= b (l/matvec a x)))
    (is (= (l/identity 3) (l/multiply a (l/inverse a))))
    (is (= -1 (l/determinant a))))
  (is (= [1/3 1/3] (l/solve [[2 1] [1 2]] [1 1])))
  (is (= 1 (l/determinant []))))

(deftest singular-and-nullspace
  (let [a [[1 2 3] [2 4 6]] basis (l/nullspace a)]
    (is (= 1 (l/rank a)))
    (is (= 2 (count basis)))
    (doseq [v basis] (is (= [0 0] (l/matvec a v)))))
  (is (= [[1 0] [0 1]] (l/nullspace [] 2)))
  (is (thrown? clojure.lang.ExceptionInfo (l/solve [[1 2] [2 4]] [1 2])))
  (is (thrown? clojure.lang.ExceptionInfo (l/solve [[1 2]] [1])))
  (is (thrown? clojure.lang.ExceptionInfo (l/matrix! [[1] [2 3]]))))

(deftest pivot-swap-and-multiply
  (is (= -1 (l/determinant [[0 1] [1 0]])))
  (is (= [2 1] (l/solve [[0 1] [1 0]] [1 2])))
  (is (= [[14 32] [32 77]] (l/multiply [[1 2 3] [4 5 6]] [[1 4] [2 5] [3 6]]))))


(deftest jacobi-rotation-with-extreme-finite-scaled-entries
  (doseq [off [0.1 -0.1] diag [-1.0 1.0]]
    (let [scale 1e308
          a [[diag off] [off (- diag)]]
          expected (Math/hypot 1.0 off)
          result (sym/eigen (mapv #(mapv (fn [x] (* scale x)) %) a))
          values (mapv #(/ % scale) (:values result))]
      (is (< (abs (+ expected (first values))) 1e-13))
      (is (< (abs (- expected (second values))) 1e-13))
      (doseq [j (range 2)]
        (let [v (mapv #(nth % j) (:vectors result))
              expected-v (mapv #(* (nth values j) %) v)]
          (is (every? #(< (abs %) 1e-13)
                      (map - (l/matvec a v) expected-v))))))))


(deftest integer-field-rank-diagnostic-agrees-with-direct-determinants
  (doseq [a (range -2 3) b (range -2 3) c (range -2 3) d (range -2 3)]
    (let [m [[a b] [c d]]
          determinant (- (* a d) (* b c))
          expected (if (not (zero? determinant)) 2
                       (if (some #(not (zero? %)) [a b c d]) 1 0))
          result (l/integer-field-rank-profile m)]
      (is (= expected (:rational-rank result)))
      (doseq [p [2 3 5]]
        (let [direct (if (not (zero? (mod determinant p))) 2
                         (if (some #(not (zero? (mod % p))) [a b c d]) 1 0))
              field (get-in result [:fields p])]
          (is (= direct (:rank field) (count (:pivot-columns field))))
          (is (= (- expected direct) (:deficit field)))))))
  (let [m [[-1 -1 -1] [-1 0 1] [-1 1 0]]
        r (l/integer-field-rank-profile m)]
    (is (= 3 (:rational-rank r)))
    (is (= 2 (get-in r [:fields 3 :rank])))
    (is (= 3 (:max-modular-lower-bound r)))
    (is (= (:fields r) (:fields (l/integer-field-rank-profile (vec (reverse m)))))))
  (is (thrown? clojure.lang.ExceptionInfo (l/integer-field-rank-profile [[1/2]]))))
