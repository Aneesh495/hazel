(ns hazel.rational-gap-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.math.rational :as r]))

(defn literal-gap-spectrum [n]
  (let [xs (sort (set (for [b (range 1 (inc n)) a (range (inc b))] (/ a b))))]
    (frequencies (map - (rest xs) xs))))

(deftest rational-gap-spectrum-matches-literal-fractions
  (doseq [n (range 1 41)]
    (let [hist (r/rational-gap-spectrum n)]
      (is (= (literal-gap-spectrum n) hist))
      (is (= 1 (reduce + (map (fn [[gap count]] (* gap count)) hist))))))
  (let [hist (r/rational-gap-spectrum 100)]
    (is (= 1381 (count hist)))
    (is (= 3044 (reduce + (vals hist))))
    (is (= 1/9900 (first (keys hist))))
    (is (= 1/100 (last (keys hist)))))
  (is (thrown? clojure.lang.ExceptionInfo (r/rational-gap-spectrum 0)))
  (is (thrown? clojure.lang.ExceptionInfo (r/rational-gap-spectrum 257))))
