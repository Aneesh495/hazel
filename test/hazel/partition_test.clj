(ns hazel.partition-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.math.partition :as p]))

(defn literal-parts [n lo family]
  (if (zero? n) [[]]
      (for [k (range lo (inc n))
            :when (or (= family :distinct) (odd? k))
            xs (literal-parts (- n k) (if (= family :distinct) (inc k) k) family)]
        (into [k] xs))))

(deftest partition-size-distributions-match-literal-enumeration
  (doseq [n (range 36) family [:odd :distinct]]
    (let [frequencies-by-length (frequencies (map count (literal-parts n 1 family)))]
      (is (= (mapv #(get frequencies-by-length % 0) (range (inc n)))
             (p/length-counts n family)))))
  (let [odd (p/length-counts 35 :odd) distinct (p/length-counts 35 :distinct)]
    (is (= 585 (reduce +' odd) (reduce +' distinct)))
    ;; Total counts agree, but length-conditioned counts are not interchangeable.
    (is (not= odd distinct))
    (is (= 1 (nth odd 35)))
    (is (= 0 (nth distinct 35))))
  (is (= [1N] (p/length-counts 0 :odd)))
  (is (thrown? clojure.lang.ExceptionInfo (p/length-counts -1 :odd)))
  (is (thrown? clojure.lang.ExceptionInfo (p/length-counts 2 :all))))
