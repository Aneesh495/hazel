(ns hazel.bracelet-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.math.bracelet :as b]))

(defn literal-rotations [w]
  (mapv (fn [i] (into (subvec w i) (subvec w 0 i))) (range (count w))))

(deftest binary-dihedral-orbits-match-literal-words
  (doseq [n (range 1 11)]
    (let [words (mapv (fn [mask] (mapv #(if (bit-test mask %) 1 0) (range n)))
                      (range (bit-shift-left 1 n)))]
      (doseq [k (range (inc n))]
        (let [ws (filter #(= k (reduce + %)) words)
              necklaces (set (map #(first (sort (literal-rotations %))) ws))
              bracelets (set (map #(first (sort (concat (literal-rotations %)
                                          (literal-rotations (vec (reverse %)))))) ws))
              got (b/binary-orbit-counts n k)]
          (is (= (count necklaces) (:necklaces got)))
          (is (= (count bracelets) (:bracelets got)))
          (is (= (* 2 n (count bracelets))
                 (+ (:rotation-fixed-sum got) (:reflection-fixed-sum got))))))))
  (let [got (b/binary-orbit-counts 60 30)]
    (is (= 1971076362005880 (:necklaces got)))
    (is (= 985538258561700 (:bracelets got))))
  (is (thrown? clojure.lang.ExceptionInfo (b/binary-orbit-counts 0 0)))
  (is (thrown? clojure.lang.ExceptionInfo (b/binary-orbit-counts 4 5))))
