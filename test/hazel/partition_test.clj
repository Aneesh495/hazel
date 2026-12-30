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

(defn literal-bounded-digits [caps]
  (if (empty? caps) [[]]
      (for [x (range (inc (first caps))) tail (literal-bounded-digits (rest caps))]
        (cons x tail))))

(deftest bounded-digit-window-counts-match-literal-populations
  (doseq [n (range 6) caps (literal-bounded-digits (repeat n 3))]
    (let [actual (p/bounded-digit-counts caps)
          literal (frequencies (map #(reduce + %) (literal-bounded-digits caps)))]
      (is (= actual (mapv #(get literal % 0) (range (inc (reduce + caps))))))
      (is (= actual (vec (reverse actual))))
      (is (every? (fn [[a b c]] (>= (*' b b) (*' a c))) (partition 3 1 actual)))))
  (let [hard (p/bounded-digit-counts (repeat 12 8))]
    (is (= 12434998005N (nth hard 48)))
    (is (= 282429536481N (reduce +' hard))))
  (is (thrown? clojure.lang.ExceptionInfo (p/bounded-digit-counts [9])))
  (is (thrown? clojure.lang.ExceptionInfo (p/bounded-digit-counts [-1]))))

(deftest partition-structural-zeros-avoid-impossible-coefficient-updates
  ;; Independent dense DP traverses every cell, even impossible counts.
  (letfn [(dense [n family]
            (let [z (vec (repeat (inc n) 0N))
                  initial (assoc-in (vec (repeat (inc n) z)) [0 0] 1N)]
              (nth (reduce (fn [table k]
                             (reduce (fn [acc weight]
                                       (reduce (fn [a parts]
                                                 (update-in a [weight parts] +' (get-in a [(- weight k) (dec parts)])))
                                               acc (range 1 (inc n))))
                                     table (if (= family :odd) (range k (inc n)) (range n (dec k) -1))))
                           initial (if (= family :odd) (range 1 (inc n) 2) (range 1 (inc n))))
                   n)))]
    (doseq [[family bound] [[:odd 22880] [:distinct 16939]]]
      (let [calls (atom 0)
            original update-in
            actual (with-redefs [clojure.core/update-in (fn [& args]
                                                         (swap! calls inc)
                                                         (apply original args))]
                     (p/length-counts 64 family))]
        (is (= (dense 64 family) actual))
        (is (= bound @calls))
        (is (= (if (= family :odd) 64 10)
               (last (keep-indexed #(when (pos? %2) %1) actual))))))))
