(ns hazel.sparse-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.fixtures :as f]
            [hazel.ctmc.projection :as p]
            [hazel.ctmc.generator :as g]
            [hazel.ctmc.sparse :as s]
            [hazel.math.linear :as l]
            [hazel.math.numeric :as n]))

(deftest sparse-dense-products
  (doseq [model [f/birth f/death f/switch]]
    (let [q (g/build (p/enumerate model)) kernel (s/compile-kernel q)
          p (mapv #(/ (inc %) (double (reduce + (range 1 (inc (:size q)))))) (range (:size q)))
          dense (g/dense q)]
      (is (< (n/distance (l/rowvec p dense) (s/generator-product kernel p)) 1e-12))
      (is (< (n/distance (l/matvec dense p) (s/backward-product kernel p)) 1e-12))
      (is (n/close? 1 (n/sum (s/stochastic-product kernel p))))
      (is (every? #(>= % 0) (s/stochastic-product kernel p)))
      (is (thrown? clojure.lang.ExceptionInfo (s/stochastic-product kernel p 0))))))

(defn- prior-generator-product
  "Row vector times Q. Signed vectors are supported for tangent equations."
  [kernel p]
  ;; All contributions to a destination add into one invocation-local buffer.
  ;; Shared kernel arrays are never changed by a forward or backward action.
  (s/dimensions! kernel p)
  (let [size (int (:size kernel))
        ^ints offsets (:offsets kernel) ^ints targets (:targets kernel)
        ^doubles rates (:rates kernel) ^doubles exits (:exits kernel)
        ^doubles input (double-array p) output (double-array size)]
    (dotimes [i size]
      (let [value (aget input i)]
        (aset-double output i (- (aget output i) (* value (aget exits i))))
        (loop [edge (aget offsets i)]
          (when (< edge (aget offsets (inc i)))
            (let [j (aget targets edge)]
              (aset-double output j (+ (aget output j) (* value (aget rates edge)))))
            (recur (inc edge))))))
    (vec output)))

(defn- prior-stochastic-product
  "Row vector times I+Q/lambda, without subtractive cancellation on the diagonal."
  ([kernel p] (prior-stochastic-product kernel p (:lambda kernel)))
  ([kernel p lambda]
   (s/dimensions! kernel p)
   (n/nonnegative! :uniformization-rate lambda)
   (when (< lambda (:lambda kernel))
     (n/fail "Uniformization rate is below a generator exit rate" {}))
   (if (zero? lambda) (mapv double p)
       ;; Evaluate the stochastic diagonal directly. Forming p+pQ/lambda
       ;; instead can cancel most of a dominant component before adding flux.
       (let [size (int (:size kernel))
             ^ints offsets (:offsets kernel) ^ints targets (:targets kernel)
             ^doubles rates (:rates kernel) ^doubles exits (:exits kernel)
             ^doubles input (double-array p) output (double-array size)
             inv (/ 1.0 (double lambda))]
         (dotimes [i size]
           (let [value (aget input i)]
             (aset-double output i (+ (aget output i) (* value (- 1.0 (* inv (aget exits i))))))
             (loop [edge (aget offsets i)]
               (when (< edge (aget offsets (inc i)))
                 (let [j (aget targets edge)]
                   (aset-double output j (+ (aget output j) (* value inv (aget rates edge)))))
                 (recur (inc edge))))))
         (vec output)))))


(deftest sparse-zero-input-support-products
  (let [size 4096 sink (dec size)
        rows (conj (mapv (fn [i] [[(mod (inc i) sink) 1.0]
                                  [(mod (+ i 2) sink) 2.0]]) (range sink)) [])
        q {:size size :sink sink :states (mapv vector (range sink))
           :rows rows :exits (conj (vec (repeat sink 3.0)) 0.0)}
        kernel (s/compile-kernel q)
        empty-input (vec (repeat size 0.0))
        sparse-input (reduce #(assoc %1 %2 (if (even? %2) 0.5 -0.25))
                             empty-input (range 0 4096 256))
        dense-input (mapv #(if (even? %) 0.5 -0.25) (range size))]
    (doseq [input [empty-input sparse-input dense-input]
            [before after] [[prior-generator-product s/generator-product]
                            [prior-stochastic-product s/stochastic-product]]]
      (let [start (System/nanoTime)
            expected (before kernel input)
            mid (System/nanoTime)
            actual (after kernel input)
            stop (System/nanoTime)]
        (is (= expected actual))
        (println "CTMC input support" (count (remove zero? input))
                 "prior edge visits" (* 2 sink)
                 "new edge visits" (* 2 (count (remove zero? (subvec input 0 sink))))
                 "prior ns" (- mid start) "new ns" (- stop mid))))))
