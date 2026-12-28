(ns hazel.backward-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.fixtures :as f]
            [hazel.ctmc.projection :as p]
            [hazel.ctmc.generator :as g]
            [hazel.analysis.backward :as b]
            [hazel.math.numeric :as n]))

(deftest exponential-waiting-equations
  (let [q (g/build (p/enumerate f/switch)) r (b/hitting q #(= [0 1] %))]
    (is (= [1.0 1.0 0.0] (:hit-probabilities r)))
    (is (n/close? 2.5 (first (:mean-times r))))
    (is (= 0.0 (second (:mean-times r))))
    (is (nil? (last (:mean-times r))))
    (is (< (:equation-residual r) 1e-12))))

(deftest extinction-and-impossibility
  (let [q (g/build (p/enumerate f/death)) r (b/hitting q #(= [0] %))
        analytic (/ (reduce + (map #(/ 1.0 %) (range 1 7))) 0.7)]
    (is (n/close? analytic (first (:mean-times r)))))
  (let [q (g/build (p/enumerate f/birth {:bounds [3]})) r (b/hitting q #(= [9] %))]
    (is (every? zero? (:hit-probabilities r)))
    (is (every? nil? (:conditional-mean-times r)))))

(deftest tiny-escape-probability-does-not-imply-finite-unconditional-mean
  ;; State 0 has a positive but tiny escape rate; state 2 must hit target 1.
  ;; The target's own outgoing escape is irrelevant after first passage.
  (let [q {:size 4 :sink 3 :states [[0] [1] [2]]
           :rows [[[1 1.0] [3 1e-12]] [[3 1.0]] [[1 2.0]] []]
           :exits [(+ 1.0 1e-12) 1.0 2.0 0.0]}
        r (b/hitting q #(= [1] %))]
    (is (> (first (:hit-probabilities r)) 0.9999999999))
    (is (nil? (first (:mean-times r))))
    (is (n/close? (/ 1.0 (+ 1.0 1e-12)) (first (:conditional-mean-times r))))
    (is (= 0.0 (second (:mean-times r))))
    (is (= 0.5 (nth (:mean-times r) 2)))
    (is (nil? (last (:mean-times r))))))
