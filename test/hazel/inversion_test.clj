(ns hazel.inversion-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.math.inversion :as i]))

(defn literal-words [cs]
  (if (every? zero? cs)
    [[]]
    (for [j (range (count cs)) :when (pos? (cs j))
          w (literal-words (update cs j dec))]
      (into [j] w))))

(defn literal-inversions [w]
  (count (for [a (range (count w)) b (range (inc a) (count w))
               :when (> (w a) (w b))] 1)))

(deftest exact-inversion-moments-match-literal-words
  (doseq [a (range 5) b (range 5) c (range 5) :when (<= (+ a b c) 9)]
    (let [cs [a b c]
          samples (map literal-inversions (literal-words cs))
          n (count samples)
          mean (/ (reduce + samples) n)
          variance (/ (reduce + (map #(* (- % mean) (- % mean)) samples)) n)]
      (is (= {:maximum (apply max samples) :mean mean :variance variance}
             (i/inversion-moments cs)))))
  (is (= {:maximum 192 :mean 96 :variance 1072/3}
         (i/inversion-moments [8 8 8])))
  (is (= {:maximum 0 :mean 0 :variance 0} (i/inversion-moments [])))
  (is (= 500000000000 (get (i/inversion-moments [1000000 1000000]) :mean)))
  (is (thrown? clojure.lang.ExceptionInfo (i/inversion-moments [1 -1]))))
